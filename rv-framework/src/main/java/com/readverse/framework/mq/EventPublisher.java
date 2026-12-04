package com.readverse.framework.mq;

/**
 * 事件发布统一抽象：业务只依赖此接口发布领域事件。
 * 本地事件总线与 RabbitMQ 两个实现按 rv.mq.enabled 配置互斥装配，
 * 业务代码零改动即可切换传输方式。
 */
public interface EventPublisher {

    /** 发布一条领域事件。 */
    void publish(DomainEvent event);
}
