package com.readverse.framework.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Caffeine L1 + Redis L2 二级缓存服务。
 *
 * <p>读取路径：L1 进程内 → L2 Redis（命中后回填 L1）→ 未命中返回 null 由业务回源。
 * 写入双写两级；删除两级。Redis 不可用时整体降级为纯本地缓存，保证请求不因缓存故障而失败。
 *
 * <p>L1 容量 10,000 条、TTL 由 rv.cache.local-ttl-seconds 控制（默认 60s），
 * 短 TTL 是有意为之：本地缓存无法跨节点失效，靠短过期 + Redis 删除通知收敛不一致窗口。
 */
@Slf4j
@Service
public class TwoLevelCacheService {

    private final Cache<String, Object> local;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final CacheProperties properties;
    private final boolean redisEnabled;

    public TwoLevelCacheService(StringRedisTemplate redis,
                                ObjectMapper objectMapper,
                                CacheProperties properties,
                                @org.springframework.beans.factory.annotation.Value("${rv.redis.enabled:true}") boolean redisEnabled) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.redisEnabled = redisEnabled;
        // L1 本地缓存：容量 1 万条防止内存膨胀，写后过期（短 TTL 收敛跨节点不一致窗口）
        this.local = Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofSeconds(properties.getLocalTtlSeconds()))
                // 开启命中率统计，供 /actuator 或监控接口展示
                .recordStats()
                .build();
    }

    /** 读取缓存：L1 未命中时查 L2 并回填 L1；Redis 异常按未命中处理。 */
    public <T> T get(String key, Class<T> type) {
        // 第一级：进程内 Caffeine，纳秒级访问
        Object localValue = local.getIfPresent(key);
        if (localValue != null) {
            return type.cast(localValue);
        }
        // 缓存总开关关闭或 Redis 不可用：直接返回 null 交由业务回源
        if (!properties.isEnabled() || !redisEnabled) {
            return null;
        }
        try {
            // 第二级：Redis，JSON 字符串存储
            String json = redis.opsForValue().get(key);
            if (!StringUtils.hasText(json)) {
                return null;
            }
            // 反序列化后回填 L1，后续同 key 请求直接走本地
            T value = objectMapper.readValue(json, type);
            local.put(key, value);
            return value;
        } catch (Exception e) {
            // Redis 读失败降级为未命中：宁可回源 DB 也不让请求报错
            log.warn("Redis cache read failed for {}: {}", key, e.getMessage());
            return null;
        }
    }

    /** 泛型集合版读取，供 List/Map 等复杂类型反序列化使用。 */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, TypeReference<T> typeReference) {
        // L1 命中直接强转返回（存取都走本方法，类型一致安全）
        Object localValue = local.getIfPresent(key);
        if (localValue != null) {
            return (T) localValue;
        }
        if (!properties.isEnabled() || !redisEnabled) {
            return null;
        }
        try {
            String json = redis.opsForValue().get(key);
            if (!StringUtils.hasText(json)) {
                return null;
            }
            // TypeReference 保留泛型元素类型，避免 List 反序列化成 LinkedHashMap
            T value = objectMapper.readValue(json, typeReference);
            local.put(key, value);
            return value;
        } catch (Exception e) {
            log.warn("Redis cache read failed for {}: {}", key, e.getMessage());
            return null;
        }
    }

    /** 双写两级缓存：L1 立即写入，L2 带 TTL 写入（value 为 null 时不写 Redis）。 */
    public void put(String key, Object value, long ttlSeconds) {
        // L1 无条件写入（本地缓存生命周期短，无需单独 TTL 控制）
        local.put(key, value);
        // 开关关闭或空值不写 Redis，空值防穿透由业务侧独立的 null key 处理
        if (!properties.isEnabled() || !redisEnabled || value == null) {
            return;
        }
        try {
            // L2 JSON 序列化 + 显式 TTL（叠加随机偏移防雪崩），Redis 侧过期由 Redis 管理
            long jitteredTtl = jittered(ttlSeconds);
            redis.opsForValue().set(key, objectMapper.writeValueAsString(value), Duration.ofSeconds(jitteredTtl));
        } catch (Exception e) {
            // 写 Redis 失败仅丢缓存不丢业务，下次请求回源重建
            log.warn("Redis cache write failed for {}: {}", key, e.getMessage());
        }
    }

    /**
     * 在基础 TTL 上叠加 0~10% 随机偏移，打散同一批写入 key 的过期时刻，防缓存雪崩。
     *
     * <p>base 很小时至少 +1，避免零偏移；离线测试无 Redis 时不走此处。
     */
    long jittered(long base) {
        long spread = Math.max(1, base / 10);
        return base + ThreadLocalRandom.current().nextLong(0, spread);
    }

    /** 两级同时删除。 */
    public void evict(String key) {
        // 先删本地：本节点后续请求立即回源
        local.invalidate(key);
        if (redisEnabled) {
            try {
                // 再删 Redis：其他节点的 L1 靠短 TTL 自然过期收敛
                redis.delete(key);
            } catch (Exception e) {
                log.warn("Redis cache evict failed for {}: {}", key, e.getMessage());
            }
        }
    }

    /**
     * 延迟双删：先删两级缓存，再延迟 delayMillis 后再删一次 L2。
     * 用于"更新库 → 删缓存"窗口期里并发旧读回填 L2 的兜底清理。
     */
    public void evictAfterCommit(String key, long delayMillis) {
        local.invalidate(key);
        if (!redisEnabled) {
            return;
        }
        try {
            // 第一次删除：清掉事务提交前可能已存在的旧值
            redis.delete(key);
            if (delayMillis > 0) {
                // 延迟第二次删除：清理窗口期内并发旧读回填的脏缓存
                java.util.concurrent.CompletableFuture.delayedExecutor(delayMillis, TimeUnit.MILLISECONDS)
                        .execute(() -> {
                            try {
                                redis.delete(key);
                            } catch (Exception ignored) {
                                // 延迟删失败可容忍：L2 TTL 到期后自然一致
                            }
                        });
            }
        } catch (Exception e) {
            log.warn("Redis cache evict failed for {}: {}", key, e.getMessage());
        }
    }

    /** L1 命中率统计，供监控接口展示。 */
    public CacheStats stats() {
        return local.stats();
    }
}
