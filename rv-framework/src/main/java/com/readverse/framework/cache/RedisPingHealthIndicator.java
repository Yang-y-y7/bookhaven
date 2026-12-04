package com.readverse.framework.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 自定义 Redis 健康检查（Actuator rvRedis 指标）。
 * 内置的 Redis 健康指示器依赖 INFO 命令解析，在部分旧版 Windows Redis 上不稳定；
 * 这里改用一次轻量 key 探测代替，能连通即视为 UP。
 */
@Component("rvRedis")
@RequiredArgsConstructor
public class RedisPingHealthIndicator implements HealthIndicator {

    private final StringRedisTemplate redis;

    @Value("${rv.redis.enabled:true}")
    private boolean enabled;

    @Override
    public Health health() {
        // Redis 关闭模式：健康检查直接 UP，不拖累整体状态
        if (!enabled) {
            return Health.up().withDetail("enabled", false).build();
        }
        try {
            // 轻量探测：EXISTS 一次空 key 即验证连通性，不依赖 INFO 命令解析
            redis.hasKey("rv:health:ping");
            return Health.up().withDetail("enabled", true).build();
        } catch (Exception e) {
            // 连不上即 DOWN，Actuator /health 汇总接口可见
            return Health.down(e).build();
        }
    }
}
