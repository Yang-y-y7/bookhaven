package com.readverse.framework.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 事件发布器：RabbitMQ 主通道 + 本地事件总线自动降级兜底（无模式开关）。
 *
 * <p>发布策略：优先投递 RabbitMQ（Topic 交换机，routing key = "event." + 类型小写）；
 * 抛 {@link AmqpException} 时 warn 并降级为进程内事件（由 AFTER_COMMIT 监听器消费），
 * 保证通知链路在 Broker 不可用时不中断。
 *
 * <p>失败冷却窗口：MQ 失败后 30s 内直接走本地，避免 chapter_read 等高频事件
 * 逐条撞连接超时；冷却到期放行一次探测，成功即恢复 MQ 通道。
 * 建连失败（localhost RST / DNS NXDOMAIN）为毫秒级，由 connection-timeout 兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FallbackEventPublisher implements EventPublisher {

    private static final long COOLDOWN_MILLIS = 30_000L;

    private final RabbitTemplate rabbitTemplate;
    private final ApplicationEventPublisher localPublisher;
    private final AtomicLong lastMqFailureAt = new AtomicLong(0);

    @Override
    public void publish(DomainEvent event) {
        // 冷却窗口外才尝试 MQ：冷却期内直接本地兜底，不逐条撞超时
        if (cooldownExpired()) {
            try {
                String routingKey = RabbitConfig.routingKey(event.type());
                // 主通道：Topic 交换机按事件类型路由
                rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, routingKey, event);
                // 投递成功即清零失败时间戳，下一条事件继续走 MQ（探测恢复）
                lastMqFailureAt.set(0);
                log.info("Published MQ event {} routingKey={}", event.eventId(), routingKey);
                return;
            } catch (AmqpException e) {
                // 记录失败时刻开启 30s 冷却，本条事件降级本地总线
                lastMqFailureAt.set(System.currentTimeMillis());
                log.warn("MQ publish failed, fallback to local bus: {} {}", event.type(), event.eventId(), e);
            }
        } else {
            log.debug("MQ cooldown active, local publish: {} {}", event.type(), event.eventId());
        }
        // 兜底通道：本地事件总线（AFTER_COMMIT 监听器消费），通知链路不因 Broker 故障中断
        localPublisher.publishEvent(event);
    }

    private boolean cooldownExpired() {
        return System.currentTimeMillis() - lastMqFailureAt.get() >= COOLDOWN_MILLIS;
    }
}
