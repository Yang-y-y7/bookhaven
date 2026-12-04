package com.readverse.framework.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** RabbitMQ 事件发布器（rv.mq.enabled=true 时启用）。
 * routing key 规则："event." + 事件类型小写，配合 Topic 交换机通配匹配。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "true")
public class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate rabbitTemplate;

    /** 发布事件到业务 Topic 交换机。 */
    @Override
    public void publish(DomainEvent event) {
        // routing key 规则："event." + 类型小写，与 RabbitConfig 中的绑定一一对应
        String routingKey = "event." + event.type().toLowerCase();
        // 消息体经 Jackson 转换器序列化为 JSON 投递
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, routingKey, event);
        log.info("Published MQ event {} routingKey={}", event.eventId(), routingKey);
    }
}
