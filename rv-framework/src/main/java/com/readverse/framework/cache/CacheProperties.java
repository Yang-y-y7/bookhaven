package com.readverse.framework.cache;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 缓存组件配置项（rv.cache 前缀）：开关、各场景 TTL 与布隆开关。 */
@Data
@Component
@ConfigurationProperties(prefix = "rv.cache")
public class CacheProperties {
    /** 缓存总开关 */
    private boolean enabled = true;
    /** L1 本地缓存 TTL（秒） */
    private long localTtlSeconds = 60;
    /** 章节详情 L2 Redis TTL（秒），写入时会叠加随机偏移防雪崩 */
    private long chapterTtlSeconds = 1800;
    /** 空值缓存 TTL（秒），用于防缓存穿透 */
    private long nullTtlSeconds = 120;
    /** 布隆过滤器开关 */
    private boolean bloomEnabled = true;
}
