package com.readverse.content.service;

import com.readverse.common.exception.BizException;
import com.readverse.content.constant.BookStatus;
import com.readverse.content.mapper.BookClickScore;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.StatBookClickMapper;
import com.readverse.framework.lock.DistributedLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 榜单重建：从 MySQL 事实整批重算，经一条 Lua 脚本原子写入 Redis。
 *
 * <p>四条不变量：
 * <ul>
 *   <li><b>替数而非累加</b>：分数是事实重算出的绝对值，重建 N 次结果一致；</li>
 *   <li><b>版本校验在脚本内</b>：Java 侧"读版本→比较→写"是 TOCTOU，脚本内比对不等则整批丢弃；</li>
 *   <li><b>版本缺失放行</b>：清库后版本 key 一并消失，此时要求版本匹配会让榜单永久为空，
 *       而重建的存在意义就是恢复它。</li>
 *   <li><b>期望版本在扫描前读取</b>：扫描期间若有另一实例（锁租约过期后）完成重建并递增版本，
 *       本批读到的旧版本会让 Lua 校验失败、过期快照整批丢弃；若扫描后才读，读到的已是新版本，
 *       校验必然通过，过期快照反而会覆盖新榜。</li>
 * </ul>
 *
 * <p>锁与版本是互补的两道防线：锁防多实例同时开工；指定 lease 后不启用自动续期，
 * 扫描超时导致锁提前释放时，由版本号拦住第二个实例的写入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RankRebuildService {

    /**
     * 原子写脚本：版本校验 → DEL 后批量 ZADD 替数 → TopK 裁剪 → INCR 版本。
     *
     * <p>为什么 DEL 而不是逐条覆盖：上次在榜、这次掉出 TopK 的书不会被 ZADD 命中，
     * 旧分会残留，甚至仍高于当前 TopK 边界。DEL 是让"缺失即消失"的唯一简单做法；
     * 脚本原子执行，外部读不到中间空窗。
     */
    private static final String LUA = """
            local rankKey = KEYS[1]
            local revKey  = KEYS[2]
            local expected = ARGV[1]
            local keep = tonumber(ARGV[2])
            local revTtl = tonumber(ARGV[3])

            local current = redis.call('GET', revKey)
            if current then
              if expected == '' or current ~= expected then
                return -1
              end
            end

            redis.call('DEL', rankKey)
            local written = 0
            for i = 4, #ARGV, 2 do
              redis.call('ZADD', rankKey, ARGV[i + 1], ARGV[i])
              written = written + 1
            end
            if keep > 0 and written > keep then
              redis.call('ZREMRANGEBYRANK', rankKey, 0, -(keep + 1))
            end

            local rev = redis.call('INCR', revKey)
            if revTtl > 0 then
              redis.call('EXPIRE', revKey, revTtl)
            end
            return rev
            """;

    private final StringRedisTemplate redis;
    private final ContentBookMapper bookMapper;
    private final StatBookClickMapper clickMapper;
    private final DistributedLock lock;

    @Value("${rv.redis.enabled:true}")
    private boolean redisEnabled;

    /** 写入 Redis 的条数上限（读侧 limit 上限 50，留 4 倍冗余）。 */
    @Value("${rv.rank.top-k:200}")
    private int topK;

    /** 版本 key 的存活时间：长时间没有重建时自然归零，读侧随之回落 DB。 */
    @Value("${rv.rank.revision-ttl-seconds:86400}")
    private long revisionTtlSeconds;

    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>(LUA, Long.class);

    /**
     * 启动自愈：与「是否启用本地调度」正交，因此不放在带调度开关的 Job 上
     * （否则外部调度平台接管时启动自愈会连带失效）。异步执行、失败只记日志。
     */
    @EventListener(ApplicationReadyEvent.class)
    @Async
    public void rebuildOnStartup() {
        if (!redisEnabled) {
            return;
        }
        try {
            rebuildAll();
        } catch (Exception e) {
            log.warn("Startup rank rebuild skipped: {}", e.getMessage());
        }
    }

    /**
     * 重建全部榜单。拿不到锁视为"其他实例正在重建"直接跳过，
     * 而不是把「系统繁忙」这种面向用户的语义抛给调度线程。
     */
    public void rebuildAll() {
        try {
            lock.execute("rank:rebuild", 0, 300, () -> {
                rebuildTotal();
                rebuildWindow("7d");
                rebuildWindow("30d");
                return null;
            });
        } catch (BizException e) {
            // 携带原始信息：锁等待超时与获取被中断是两类事件，不能都打成"锁被占"；
            // 同时未来 action 内若新增 BizException 抛出点，这里不会再把它伪装成锁竞争
            log.debug("Rank rebuild skipped: {}", e.getMessage());
        }
    }

    /** 总榜：按累计访问量倒序，仅上架、未删除、访问量大于 0（取数形状与降级路径共用 {@link RankService#selectTotalCandidates}）。 */
    private void rebuildTotal() {
        // 期望版本必须在扫描前读取（类 javadoc 第四条不变量），否则过期快照会通过校验覆盖新榜
        String expected = currentRevision("all");
        List<RankService.RankCandidate> candidates =
                RankService.candidatesFromBooks(RankService.selectTotalCandidates(bookMapper, topK));
        writeBoard("all", expected, candidates);
    }

    /** 窗口榜：按日点击事实的区间求和，与降级查询共用同一个起点函数与聚合 SQL。 */
    private void rebuildWindow(String normalized) {
        String expected = currentRevision(normalized);
        LocalDate from = RankService.windowStart(normalized, LocalDate.now());
        List<BookClickScore> scores = clickMapper.selectTopByRange(from, BookStatus.ON_SHELF, topK);
        writeBoard(normalized, expected, RankService.candidatesFromScores(scores));
    }

    /** 一次原子写：期望版本交给 Lua 校验并替数 → 日志记录结果。expected 必须在扫描前读取（调用方保证）。 */
    private void writeBoard(String normalized, String expected, List<RankService.RankCandidate> candidates) {
        String revKey = RankService.revKeyOf(normalized);

        List<String> args = new ArrayList<>();
        args.add(expected == null ? "" : expected);
        args.add(String.valueOf(topK));
        args.add(String.valueOf(revisionTtlSeconds));
        for (RankService.RankCandidate candidate : candidates) {
            args.add(String.valueOf(candidate.bookId()));
            args.add(String.valueOf(candidate.score()));
        }

        Long revision = redis.execute(script, List.of(RankService.rankKeyOf(normalized), revKey),
                args.toArray(new String[0]));
        if (revision != null && revision < 0) {
            log.info("{} board rebuild discarded as stale batch", normalized);
        } else {
            log.debug("{} board rebuilt: {} books, revision {}", normalized, candidates.size(), revision);
        }
    }

    /** 当前版本值；不存在（从未重建或已过期）返回 null，Lua 侧按「版本缺失放行」处理。 */
    private String currentRevision(String normalized) {
        return redis.opsForValue().get(RankService.revKeyOf(normalized));
    }
}
