// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.constant.BookStatus;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.BookClickScore;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.StatBookClickMapper;
import com.readverse.content.vo.RankItemVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 排行榜服务：Redis 只存「从 MySQL 事实重建出来的派生榜单」。
 *
 * <p>边界：MySQL 是唯一权威事实（累计访问量、按日点击事实），Redis 里三把 ZSet 与三把版本 key
 * 都可以整批丢弃重建。判定标准：删掉全部 {@code rv:rank:book:*} 后，读请求立刻返回完整榜单
 * （走库），并在一个重建周期内恢复缓存路径。
 *
 * <p>读侧只信任「确实成功重建过」的榜（版本 key 存在）；写入侧由
 * {@link RankRebuildService} 用一条 Lua 脚本原子完成版本校验、替数、裁剪与版本递增。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RankService {

    /** 榜单类型归一化：all / 7d / 30d，非法值与大小写回落总榜。全仓只允许这一处解释 type。 */
    public static String normalize(String type) {
        // null 回落总榜
        if (type == null) {
            return "all";
        }
        // trim + 小写后再判定：type=ALL / " 7d" 这类输入不应各自落在不同 key 上
        String lower = type.trim().toLowerCase(java.util.Locale.ROOT);
        // 白名单：只认三种归一化类型，其余回落总榜
        return switch (lower) {
            case "all", "7d", "30d" -> lower;
            default -> "all";
        };
    }

    /** 限流分桶 key：与榜单读口径同源（非法值与大小写回落总榜），变体输入不各自成桶。 */
    public static String rateBucketOf(String type) {
        return "rank:" + normalize(type);
    }

    /** 榜单 ZSet key 由归一化后的类型派生。 */
    public static String rankKeyOf(String normalized) {
        return "rv:rank:book:" + normalized;
    }

    /** 版本 key 由归一化后的类型派生（必须与 rankKeyOf 同源）。 */
    public static String revKeyOf(String normalized) {
        return "rv:rank:book:rev:" + normalized;
    }

    /**
     * 窗口榜的统计起点：含今天在内共 N 天（7 日 → 今天减 6，30 日 → 今天减 29）。
     * 总榜没有窗口，返回 null。重建取数与降级查询必须共用本方法，否则两条路径统计天数不一致。
     */
    public static LocalDate windowStart(String normalized, LocalDate today) {
        return switch (normalized) {
            // 7 日榜：含今天共 7 天
            case "7d" -> today.minusDays(6);
            // 30 日榜：含今天共 30 天
            case "30d" -> today.minusDays(29);
            // 总榜无窗口
            default -> null;
        };
    }

    /** 榜单候选：按分数倒序的 (书 ID, 分数)。 */
    public record RankCandidate(Long bookId, double score) {
    }

    /** 编排名次后的条目：rank 为最终展示名次（跳过者不占位）。 */
    public record RankedItem(int rank, Long bookId, double score) {
    }

    /**
     * 候选筛选与名次编排：跳过书不存在或非上架的候选，名次连续不留空洞。
     * 纯函数，供 Redis 分支与降级分支共用以保证两条路径过滤口径一致。
     */
    public static List<RankedItem> rank(List<RankCandidate> ordered, Map<Long, ContentBook> books) {
        // 结果容器
        List<RankedItem> result = new ArrayList<>();
        // 名次从 1 开始，跳过者不占位
        int rank = 1;
        for (RankCandidate candidate : ordered) {
            // 按候选书 ID 查书籍
            ContentBook book = books.get(candidate.bookId());
            // 书不存在或非上架：跳过
            if (book == null || !BookStatus.ON_SHELF.equals(book.getStatus())) {
                continue;
            }
            // 有效候选：编排当前名次（rank++）
            result.add(new RankedItem(rank++, candidate.bookId(), candidate.score()));
        }
        return result;
    }

    /**
     * 总榜取数：仅上架、未删除、访问量大于 0，按累计访问量倒序截断。
     * 重建与降级共用本方法——「口径必须一致」由共用保证，不靠两处复制维持。
     */
    public static List<ContentBook> selectTotalCandidates(ContentBookMapper bookMapper, int limit) {
        return bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                // 仅上架
                .eq(ContentBook::getStatus, BookStatus.ON_SHELF)
                // 未软删
                .eq(ContentBook::getDeleted, 0)
                // 访问量大于 0
                .gt(ContentBook::getVisitCount, 0)
                // 按累计访问量倒序
                .orderByDesc(ContentBook::getVisitCount)
                // 截断到 limit
                .last("limit " + limit));
    }

    /** 书籍实体 → 榜单候选：累计访问量即分数。 */
    public static List<RankCandidate> candidatesFromBooks(List<ContentBook> books) {
        return books.stream()
                // 访问量 null 兜底 0
                .map(b -> new RankCandidate(b.getId(),
                        b.getVisitCount() == null ? 0 : b.getVisitCount().doubleValue()))
                .toList();
    }

    /** 日点击聚合 → 榜单候选：区间点击之和即分数（投影 score 为 Double，与 RankCandidate 同形免二次转换）。 */
    public static List<RankCandidate> candidatesFromScores(List<BookClickScore> scores) {
        return scores.stream()
                // 分数 null 兜底 0
                .map(s -> new RankCandidate(s.bookId(), s.score() == null ? 0 : s.score()))
                .toList();
    }

    // Redis 操作模板
    private final StringRedisTemplate redis;
    // 书籍 Mapper
    private final ContentBookMapper bookMapper;
    // 点击事实 Mapper
    private final StatBookClickMapper clickMapper;
    // 书籍视图组装器
    private final BookAssembler assembler;

    // 读取 Redis 总开关，默认开启
    @Value("${rv.redis.enabled:true}")
    // 关闭时读路径直接走库
    private boolean redisEnabled;

    /**
     * 记录一次书籍点击：三把榜 key 各 +1，供两次重建之间的实时性。
     *
     * <p>只是增量视图，不是事实——它会被下一轮重建的整批替数覆盖，所以丢了也不影响正确性。
     * 跨天边界与 7 日窗口的单向漂移（ZSet 只加不减）上界为一个重建周期，由重建归位。
     */
    public void recordClick(Long bookId) {
        // 空书 ID 忽略
        if (bookId == null) {
            return;
        }
        try {
            // ZINCRBY 原子自增，并发点击不丢计数
            String member = String.valueOf(bookId);
            // 总榜 +1
            redis.opsForZSet().incrementScore(rankKeyOf("all"), member, 1);
            // 7 日榜 +1
            redis.opsForZSet().incrementScore(rankKeyOf("7d"), member, 1);
            // 30 日榜 +1
            redis.opsForZSet().incrementScore(rankKeyOf("30d"), member, 1);
        } catch (Exception e) {
            // 排行榜属可降级功能，Redis 故障不影响阅读主流程
            log.debug("Record rank click failed: {}", e.getMessage());
        }
    }

    /**
     * 查询排行：先试缓存（仅当该榜重建过），否则回落同口径的库查询。
     *
     * @param type  all / 7d / 30d（非法值与大小写回落总榜）
     * @param limit 返回条数（1~50）
     */
    public List<RankItemVO> top(String type, int limit) {
        // limit 夹到 [1,50]
        int size = Math.min(50, Math.max(1, limit));
        // 归一化后走缓存优先路径
        return topBoard(normalize(type), size);
    }

    /**
     * 缓存优先的读路径。信任条件是「版本 key 存在」而不是「结果非空」：
     * 有数据无版本等价于这份榜不是重建产物、是实时增量零星拼出来的，必须走库。
     */
    private List<RankItemVO> topBoard(String normalized, int size) {
        if (redisEnabled) {
            try {
                // 仅当版本 key 存在（确实重建过）才信任缓存
                if (Boolean.TRUE.equals(redis.hasKey(revKeyOf(normalized)))) {
                    List<RankItemVO> items = fromBoard(rankKeyOf(normalized), size);
                    // 缓存有数据：直接返回
                    if (!items.isEmpty()) {
                        return items;
                    }
                }
            } catch (Exception e) {
                // Redis 异常：记录后回落库查询
                log.warn("Read rank board from Redis failed, fallback to DB: {}", e.getMessage());
            }
        }
        // 缓存不可用：回落库查询
        return fromDb(normalized, size);
    }

    /** 降级查询：总榜按累计访问量、窗口榜按日表区间求和，与 Redis 侧口径一致。 */
    private List<RankItemVO> fromDb(String normalized, int size) {
        // 窗口榜起点；总榜返回 null
        LocalDate from = windowStart(normalized, LocalDate.now());
        if (from == null) {
            // 总榜走独立降级路径
            return fromDbTotal(size);
        }
        // 窗口榜：从日点击事实取 TopN
        List<BookClickScore> scores = clickMapper.selectTopByRange(from, BookStatus.ON_SHELF, size);
        // 投影为候选并编排名次
        List<RankCandidate> ordered = candidatesFromScores(scores);
        Map<Long, ContentBook> books = loadBooks(ordered.stream().map(RankCandidate::bookId).toList());
        return toVos(rank(ordered, books), books);
    }

    /** 总榜降级：按累计访问量倒序，与重建口径一致（仅上架、未删除、访问量大于 0）。 */
    private List<RankItemVO> fromDbTotal(int size) {
        // 与重建共用取数方法
        List<ContentBook> books = selectTotalCandidates(bookMapper, size);
        // 投影为候选
        List<RankCandidate> ordered = candidatesFromBooks(books);
        // 建书籍索引并编排名次
        Map<Long, ContentBook> bookMap = toBookMap(books);
        return toVos(rank(ordered, bookMap), bookMap);
    }

    /** ZSet 结果转 VO：批量查书籍信息后按分数倒序编排名次（过滤口径由 {@link #rank} 统一）。 */
    private List<RankItemVO> fromBoard(String key, int size) {
        // 按分数倒序取 TopN 元组
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redis.opsForZSet().reverseRangeWithScores(key, 0, size - 1);
        // 无数据返回空列表
        if (tuples == null || tuples.isEmpty()) {
            return List.of();
        }
        // 元组转候选：成员转书 ID，分数 null 兜底 0
        List<RankCandidate> ordered = tuples.stream()
                .map(t -> new RankCandidate(Long.valueOf(t.getValue()),
                        t.getScore() == null ? 0 : t.getScore()))
                .toList();
        // 批量补书籍信息并编排名次
        Map<Long, ContentBook> books = loadBooks(ordered.stream().map(RankCandidate::bookId).toList());
        return toVos(rank(ordered, books), books);
    }

    /** 批量补齐书籍信息，避免逐名次查库（N+1）。 */
    private Map<Long, ContentBook> loadBooks(List<Long> ids) {
        // 空 ID 列表返回空 Map
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        // 一次批量查库后建索引
        return toBookMap(bookMapper.selectBatchIds(ids));
    }

    /** 实体列表 → id 索引表（总榜降级与 ZSet 结果装配共用同一建图形状）。 */
    private static Map<Long, ContentBook> toBookMap(List<ContentBook> books) {
        Map<Long, ContentBook> bookMap = new HashMap<>();
        // 逐本入图
        books.forEach(book -> bookMap.put(book.getId(), book));
        return bookMap;
    }

    // 编排结果转 VO 实现
    private List<RankItemVO> toVos(List<RankedItem> ranked, Map<Long, ContentBook> books) {
        return ranked.stream()
                // 名次 + 书籍卡片 + 分数
                .map(item -> new RankItemVO(item.rank(), assembler.toCard(books.get(item.bookId())),
                        item.score()))
                .toList();
    }
}
