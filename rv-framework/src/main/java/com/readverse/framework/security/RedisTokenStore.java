package com.readverse.framework.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis 会话存储实现（默认，rv.redis.enabled=true 时启用）。
 * key 规则：rv:auth:token:{jti} → LoginUser JSON，TTL 与 Token 有效期同步，
 * 到期 Redis 自动回收，无需额外清理任务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisTokenStore implements TokenStore {

    /** 会话 key 前缀 */
    private static final String PREFIX = "rv:auth:token:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    @Override
    public void save(String jti, LoginUser user, long ttlSeconds) {
        try {
            // 会话 JSON 与 Token 同 TTL：Token 过期 Redis 自动回收，无需清理任务
            redis.opsForValue().set(PREFIX + jti, objectMapper.writeValueAsString(user), Duration.ofSeconds(ttlSeconds));
        } catch (Exception e) {
            // 保存失败必须抛出：登录不落会话等于发了张"无法认证"的 Token
            throw new IllegalStateException("保存登录状态失败", e);
        }
    }

    @Override
    public LoginUser get(String jti) {
        try {
            String json = redis.opsForValue().get(PREFIX + jti);
            // 查不到即已登出/撤销：返回 null 由过滤器保持匿名
            return json == null ? null : objectMapper.readValue(json, LoginUser.class);
        } catch (Exception e) {
            // 读失败按"无会话"处理，宁可不认证也不让请求报错
            log.warn("读取登录状态失败: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public void remove(String jti) {
        try {
            // 删 jti 即登出生效：下一次请求会话查不到，Token 即使未过期也失效
            redis.delete(PREFIX + jti);
        } catch (Exception e) {
            log.warn("删除登录状态失败: {}", e.getMessage());
        }
    }
}
