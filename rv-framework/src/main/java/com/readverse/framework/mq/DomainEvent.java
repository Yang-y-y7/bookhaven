package com.readverse.framework.mq;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 统一领域事件体：所有异步链路（审核通知、阅读统计等）共用的事件契约。
 *
 * <p>eventId 用于全链路追踪与消费端幂等；type 同时充当 RabbitMQ 的
 * routing key 组成部分（"event." + type 小写）；payload 承载业务快照数据。
 */
public record DomainEvent(String eventId, String type, Long bizId, Instant occurredAt, Map<String, Object> payload) {

    /** 工厂方法：自动生成 eventId 与发生时间。 */
    public static DomainEvent of(String type, Long bizId, Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID().toString().replace("-", ""), type, bizId, Instant.now(), payload);
    }
}
