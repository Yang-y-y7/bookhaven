package com.readverse.framework.mq;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * RabbitMQ 拓扑装配（rv.mq.enabled=true 时启用）。
 *
 * <p>拓扑结构：一个 Topic 交换机 rv.event.topic，按事件类型 routing key
 * （event.book_audit_passed / event.book_audit_rejected / event.chapter_read /
 * event.book_created）路由到三个业务队列；每个业务队列绑定死信交换机
 * rv.event.dlx，消费失败的消息落入对应 DLQ 待人工排查重放。
 * 消息体使用 Jackson JSON 序列化，保证与本地事件总线共用同一 DomainEvent 结构。
 */
@Configuration
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "true")
public class RabbitConfig {

    /** 业务事件 Topic 交换机 */
    public static final String EXCHANGE = "rv.event.topic";
    /** 死信交换机 */
    public static final String DLX = "rv.event.dlx";
    /** 审核通知队列 */
    public static final String NOTIFY_QUEUE = "rv.notify.audit";
    /** 阅读统计队列 */
    public static final String STATS_QUEUE = "rv.stats.read";
    /** 书籍创建事件队列 */
    public static final String BOOK_QUEUE = "rv.book.created";

    /** 业务事件交换机（持久化、不自动删除）。 */
    @Bean
    public TopicExchange eventExchange() {
        // durable=true：Broker 重启后交换机不丢
        return new TopicExchange(EXCHANGE, true, false);
    }

    /** 死信交换机，接收各业务队列拒绝/过期的消息。 */
    @Bean
    public TopicExchange deadLetterExchange() {
        return new TopicExchange(DLX, true, false);
    }

    /** 通知队列：声明死信交换机与死信 routing key，消费失败消息转入 DLQ。 */
    @Bean
    public Queue notifyQueue() {
        // durable 队列 + 死信参数：消费抛异常的消息自动转入 rv.notify.audit.dlq
        return QueueBuilder.durable(NOTIFY_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey("dead.notify")
                .build();
    }

    /** 统计队列。 */
    @Bean
    public Queue statsQueue() {
        // 阅读事件量大，同样挂死信兜底，统计丢失可从 DLQ 重放
        return QueueBuilder.durable(STATS_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey("dead.stats")
                .build();
    }

    /** 书籍创建事件队列。 */
    @Bean
    public Queue bookQueue() {
        return QueueBuilder.durable(BOOK_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey("dead.book")
                .build();
    }

    /** 审核通知的死信队列。 */
    @Bean
    public Queue notifyDeadQueue() {
        // 死信落此队列待人工排查，不自动丢弃
        return QueueBuilder.durable("rv.notify.audit.dlq").build();
    }

    /** 审核通过事件 → 通知队列。 */
    @Bean
    public Binding notifyBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with("event.book_audit_passed");
    }

    /** 审核拒绝事件 → 同一通知队列（消费端按事件类型区分文案）。 */
    @Bean
    public Binding notifyRejectedBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with("event.book_audit_rejected");
    }

    /** 阅读事件 → 统计队列。 */
    @Bean
    public Binding statsBinding() {
        return BindingBuilder.bind(statsQueue()).to(eventExchange()).with("event.chapter_read");
    }

    /** 书籍创建事件 → 书籍队列。 */
    @Bean
    public Binding bookBinding() {
        return BindingBuilder.bind(bookQueue()).to(eventExchange()).with("event.book_created");
    }

    /** 死信路由绑定：dead.notify → 审核 DLQ。 */
    @Bean
    public Binding notifyDeadBinding() {
        return BindingBuilder.bind(notifyDeadQueue()).to(deadLetterExchange()).with("dead.notify");
    }

    /** 事件 JSON 序列化转换器，与本地事件总线共用 DomainEvent 结构。 */
    @Bean
    public Jackson2JsonMessageConverter messageConverter(ObjectMapper objectMapper) {
        // 用全局 ObjectMapper：Long→String、时间格式等规则对消息体同样生效
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        // 发送端也走 JSON 转换器，保证收发两侧序列化对称
        template.setMessageConverter(converter);
        return template;
    }
}
