package com.readverse.framework.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 Redis Bitmap（GETBIT/SETBIT）自实现的布隆过滤器，不依赖 RedisBloom 模块。
 *
 * <p>参数：2^24 位（16M bit ≈ 2MB 内存）+ 4 路独立哈希（MD5 摘要切分）。
 * 用于章节详情接口防缓存穿透：查询前先过布隆，"肯定不存在"的 ID 直接拦截，
 * 避免恶意/异常 ID 打穿缓存直击数据库。
 *
 * <p>容错设计：
 * <ul>
 *   <li>Redis 中布隆 key 不存在（被清空/重启未预热）→ fail-open 放行，
 *       宁可让请求穿透也不误杀真实数据产生 404；</li>
 *   <li>Redis 读写异常 → 降级到本地 BitSet 镜像判定；</li>
 *   <li>本地始终维护一份镜像，双端写入保证两边一致。</li>
 * </ul>
 */
@Slf4j
@Service
public class BloomFilterService {

    /** Redis 中的布隆位图 key */
    private static final String KEY = "rv:bloom:chapter";
    /** 位图大小：2^24 位 */
    private static final int BIT_SIZE = 1 << 24;
    private static final int MASK = BIT_SIZE - 1;
    /** 哈希函数个数：误判率随 k 增大先降后升，4 路对当前规模是合理取值 */
    private static final int HASHES = 4;

    private final StringRedisTemplate redis;
    private final CacheProperties properties;
    private final boolean redisEnabled;
    private final BitSet localBits = new BitSet(BIT_SIZE);
    private final AtomicLong added = new AtomicLong();

    public BloomFilterService(StringRedisTemplate redis,
                              CacheProperties properties,
                              @Value("${rv.redis.enabled:true}") boolean redisEnabled) {
        this.redis = redis;
        this.properties = properties;
        this.redisEnabled = redisEnabled;
    }

    /** 加入一个章节 ID：本地 BitSet 与 Redis 位图同步置位。 */
    public void add(Long chapterId) {
        // 空值与开关关闭直接跳过
        if (chapterId == null || !properties.isBloomEnabled()) {
            return;
        }
        // 4 路哈希求出 4 个位图下标
        int[] indexes = indexes(String.valueOf(chapterId));
        // 本地镜像同步更新（synchronized 保护 BitSet 非线程安全操作）
        synchronized (localBits) {
            for (int index : indexes) {
                localBits.set(index);
            }
        }
        if (redisEnabled) {
            try {
                // Redis 侧逐位 SETBIT；即使部分失败下次同步仍会补齐（幂等）
                for (int index : indexes) {
                    redis.opsForValue().setBit(KEY, index, true);
                }
            } catch (Exception e) {
                // 写 Redis 失败可容忍：本地镜像仍有记录，Redis 重启后靠预热重建
                log.warn("Bloom add failed: {}", e.getMessage());
            }
        }
        // 计数自增，供监控展示布隆规模
        added.incrementAndGet();
    }

    /**
     * 判定章节 ID"可能存在"：任意一位为 0 即肯定不存在（返回 false 拦截请求）。
     * 全部为 1 只代表可能存在，仍需走正常缓存/DB 链路。
     */
    public boolean mightContain(Long chapterId) {
        // 空值/开关关闭时不拦截（放行），由后续链路兜底
        if (chapterId == null || !properties.isBloomEnabled()) {
            return true;
        }
        int[] indexes = indexes(String.valueOf(chapterId));
        if (redisEnabled) {
            try {
                // If Redis was flushed/restarted, fail open instead of false-negative 404s.
                // fail-open：位图不存在说明未预热，宁可放行穿透也不误杀真实章节
                if (!Boolean.TRUE.equals(redis.hasKey(KEY))) {
                    return true;
                }
                // 逐位检查：任何一位为 0 即"肯定不存在"
                for (int index : indexes) {
                    Boolean bit = redis.opsForValue().getBit(KEY, index);
                    if (!Boolean.TRUE.equals(bit)) {
                        return false;
                    }
                }
                return true;
            } catch (Exception e) {
                // Redis 异常降级本地镜像继续判定
                log.warn("Bloom read failed, fallback to local: {}", e.getMessage());
            }
        }
        // 本地 BitSet 镜像判定：逻辑与 Redis 侧完全一致
        synchronized (localBits) {
            for (int index : indexes) {
                if (!localBits.get(index)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 启动预热：批量灌入已有章节 ID，避免冷启动期误拦。 */
    public void init(Collection<Long> chapterIds) {
        if (chapterIds == null || chapterIds.isEmpty()) {
            return;
        }
        // 逐个 add：本地镜像与 Redis 位图同步建立
        chapterIds.forEach(this::add);
        log.info("Bloom filter warmed with {} chapter ids", added.get());
    }

    /** 已加入元素计数。 */
    public long size() {
        return added.get();
    }

    /**
     * 计算 4 路哈希下标：对输入做 MD5 得到 16 字节摘要，
     * 每 4 字节取一个 int，共 4 个互不相同的哈希值，再映射到位图下标范围。
     */
    private int[] indexes(String value) {
        try {
            // MD5 确定性摘要：同一输入永远得到同一组下标
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            int[] result = new int[HASHES];
            for (int i = 0; i < HASHES; i++) {
                // 摘要每 4 字节拼成一个 32 位 int，等效 4 个独立哈希函数
                int offset = i * 4;
                int value32 = ((bytes[offset] & 0xff) << 24)
                        | ((bytes[offset + 1] & 0xff) << 16)
                        | ((bytes[offset + 2] & 0xff) << 8)
                        | (bytes[offset + 3] & 0xff);
                // abs 去符号后与 MASK 相与，收敛到 [0, 2^24) 下标范围
                result[i] = Math.abs(value32) & MASK;
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("MD5 not available", e);
        }
    }
}
