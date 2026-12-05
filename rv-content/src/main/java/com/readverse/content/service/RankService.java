package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.constant.BookStatus;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.RankItemVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 排行榜服务：基于 Redis ZSet 的点击量排行（总榜 / 7 日 / 30 日）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>点击事件双写：当日榜（按天分 key，40 天过期自动滚动清理）+ 总榜；</li>
 *   <li>周期榜用 ZUNIONSTORE 把最近 N 个日榜聚合到临时 key，缓存 5 分钟
 *       避免每次请求都做聚合运算；</li>
 *   <li>Redis 不可用时降级为按 visit_count 字段的 DB 排序查询。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RankService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    /** 总榜 ZSet key */
    private static final String TOTAL_KEY = "rv:rank:click:total";
    /** 日榜 key 前缀：rv:rank:click:{yyyyMMdd} */
    private static final String DAILY_PREFIX = "rv:rank:click:";

    private final StringRedisTemplate redis;
    private final ContentBookMapper bookMapper;
    private final BookAssembler assembler;

    @Value("${rv.redis.enabled:true}")
    private boolean redisEnabled;

    /** 记录一次书籍点击：日榜与总榜各 +1，失败静默不影响主流程。 */
    public void recordClick(Long bookId) {
        if (bookId == null) {
            return;
        }
        // 日榜按天分 key，天然滚动；ZSet member 是书籍 ID、score 是点击数
        String dailyKey = DAILY_PREFIX + LocalDate.now().format(DAY);
        try {
            // ZINCRBY 原子自增，并发点击不丢计数
            redis.opsForZSet().incrementScore(dailyKey, String.valueOf(bookId), 1);
            redis.opsForZSet().incrementScore(TOTAL_KEY, String.valueOf(bookId), 1);
            // 日榜 40 天过期：周期榜最多聚合 30 天，留 10 天余量
            redis.expire(dailyKey, Duration.ofDays(40));
        } catch (Exception e) {
            // 排行榜属可降级功能，Redis 故障不影响阅读主流程
            log.debug("Record rank click failed: {}", e.getMessage());
        }
    }

    /**
     * 查询排行：type=all 走总榜，7d/30d 聚合日榜；Redis 失败降级 DB 查询。
     *
     * @param type  all / 7d / 30d
     * @param limit 返回条数（1~50）
     */
    public List<RankItemVO> top(String type, int limit) {
        int size = Math.min(50, Math.max(1, limit));
        String normalized = type == null ? "all" : type.toLowerCase();
        if (redisEnabled) {
            try {
                String key = rankKey(normalized);
                if (key != null) {
                    return fromZset(key, size);
                }
            } catch (Exception e) {
                // Redis 异常降级为 visit_count 字段 DB 排序，牺牲实时性保可用
                log.warn("Read rank from Redis failed, fallback to DB: {}", e.getMessage());
            }
        }
        List<ContentBook> books = bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                .eq(ContentBook::getStatus, BookStatus.ON_SHELF)
                .orderByDesc(ContentBook::getVisitCount)
                .last("limit " + size));
        List<RankItemVO> result = new ArrayList<>();
        int rank = 1;
        for (ContentBook book : books) {
            result.add(new RankItemVO(rank++, assembler.toCard(book), book.getVisitCount() == null ? 0 : book.getVisitCount()));
        }
        return result;
    }

    /**
     * 解析周期榜目标 key：聚合结果缓存 5 分钟，命中直接复用，
     * 避免高频请求反复执行 ZUNIONSTORE。
     */
    private String rankKey(String type) {
        if ("all".equals(type)) {
            return TOTAL_KEY;
        }
        int days = "7d".equals(type) ? 7 : "30d".equals(type) ? 30 : 0;
        if (days == 0) {
            return TOTAL_KEY;
        }
        // 收集最近 N 天的日榜 key（今天、昨天、……）
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            keys.add(DAILY_PREFIX + LocalDate.now().minusDays(i).format(DAY));
        }
        // 聚合结果 key 按天区分，跨天后自动重新聚合
        String dest = "rv:rank:" + type + ":" + LocalDate.now().format(DAY);
        if (Boolean.TRUE.equals(redis.hasKey(dest))) {
            // 已有当日聚合结果，直接复用省掉 ZUNIONSTORE 开销
            return dest;
        }
        String first = keys.remove(0);
        if (keys.isEmpty()) {
            // 仅一天有数据时无需聚合，直接返回日榜本身
            return first;
        }
        // ZUNIONSTORE 把 N 个日榜 score 求和到临时 key
        redis.opsForZSet().unionAndStore(first, keys, dest);
        redis.expire(dest, Duration.ofMinutes(5));
        return dest;
    }

    /** ZSet 结果转 VO：批量查书籍信息后按 ZSet 排序组装名次。 */
    private List<RankItemVO> fromZset(String key, int size) {
        // 按分数倒序取 TopN
        Set<ZSetOperations.TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(key, 0, size - 1);
        if (tuples == null || tuples.isEmpty()) {
            return List.of();
        }
        List<Long> ids = tuples.stream().map(t -> Long.valueOf(t.getValue())).toList();
        // 一次批量查询补齐书籍信息，避免逐名次查库（N+1）
        Map<Long, ContentBook> bookMap = new HashMap<>();
        List<ContentBook> books = bookMapper.selectBatchIds(ids);
        books.forEach(book -> bookMap.put(book.getId(), book));
        List<RankItemVO> result = new ArrayList<>();
        int rank = 1;
        // 按 ZSet 返回顺序（分数倒序）依次编名次
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            ContentBook book = bookMap.get(Long.valueOf(tuple.getValue()));
            if (book != null) {
                result.add(new RankItemVO(rank++, assembler.toCard(book),
                        tuple.getScore() == null ? 0 : tuple.getScore()));
            }
        }
        return result;
    }

    /** 指定榜单的书籍 ID 列表（首页"热门榜单"模块取数用）。 */
    public List<Long> topIds(String type, int limit) {
        return top(type, limit).stream().map(item -> item.book().id()).toList();
    }
}
