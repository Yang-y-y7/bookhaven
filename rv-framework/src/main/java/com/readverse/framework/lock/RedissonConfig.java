package com.readverse.framework.lock;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 客户端装配（rv.redis.enabled=true 时启用）。
 * 复用 Spring Data Redis 的连接配置，连接池按演示规模收窄（2~8）。
 */
@Configuration
@ConditionalOnProperty(name = "rv.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedissonConfig {

    /** 创建 Redisson 单机模式客户端，应用关闭时自动 shutdown 释放连接。 */
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(@Value("${spring.data.redis.host:localhost}") String host,
                                         @Value("${spring.data.redis.port:6379}") int port,
                                         @Value("${spring.data.redis.password:}") String password,
                                         @Value("${spring.data.redis.database:0}") int database) {
        Config config = new Config();
        config.useSingleServer()
                // 复用 Spring Data Redis 的连接配置，两套客户端指向同一 Redis
                .setAddress("redis://" + host + ":" + port)
                .setDatabase(database)
                // 空密码显式置 null，避免 Redisson 用空串认证报错
                .setPassword(password == null || password.isBlank() ? null : password)
                // 连接池按演示规模收窄：最小 2、上限 8，够用且省资源
                .setConnectionMinimumIdleSize(2)
                .setConnectionPoolSize(8);
        return Redisson.create(config);
    }
}
