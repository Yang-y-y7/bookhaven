package com.readverse.framework.mq;

/**
 * 事件发布统一抽象：业务只依赖此接口发布领域事件，不感知传输方式。
 * 唯一实现 FallbackEventPublisher——RabbitMQ 主通道 + 本地事件总线自动降级兜底。
 */
public interface EventPublisher {

    /** 发布一条领域事件。 */
    void publish(DomainEvent event);
}
