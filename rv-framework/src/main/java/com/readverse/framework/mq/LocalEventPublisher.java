package com.readverse.framework.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 本地事件总线发布器（默认模式，rv.mq.enabled=false 或未配置时启用）。
 * 基于 Spring ApplicationEventPublisher 进程内发布，无需消息中间件。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "false", matchIfMissing = true)
public class LocalEventPublisher implements EventPublisher {

    private final ApplicationEventPublisher publisher;

    /** 进程内发布事件，由 @EventListener 监听器消费。 */
    @Override
    public void publish(DomainEvent event) {
        // debug 级日志：本地发布高频（阅读事件），不污染业务日志
        log.debug("Publishing local event {} {}", event.type(), event.eventId());
        // Spring 事件广播：同步调用监听器，无网络开销
        publisher.publishEvent(event);
    }
}
