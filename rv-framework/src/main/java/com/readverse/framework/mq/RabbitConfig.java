package com.readverse.framework.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

/**
 * RabbitMQ 拓扑装配（常驻声明；连接由 RabbitAdmin 首次连接时惰性初始化，
 * broker 不可用时闲置无害，应用照常启动）。
 *
 * <p>拓扑结构：一个 Topic 交换机 rv.event.topic，按事件类型 routing key
 * （"event." + 类型小写）路由到两个业务队列；每个业务队列绑定死信交换机
 * rv.event.dlx，消费失败的消息落入对应 DLQ 待人工排查重放。
 * 消息体使用 Jackson JSON 序列化，保证与本地事件总线共用同一 DomainEvent 结构。
 *
 * <p>路由键以 {@link EventTypes} 常量为唯一来源（编译期防拼错），
 * {@code EventBindingCoverageTest} 断言每个事件类型都有绑定。
 */
@Slf4j
@Configuration
public class RabbitConfig {

    /** 业务事件 Topic 交换机 */
    public static final String EXCHANGE = "rv.event.topic";
    /** 死信交换机 */
    public static final String DLX = "rv.event.dlx";
    /** 审核通知队列 */
    public static final String NOTIFY_QUEUE = "rv.notify.audit";
    /** 阅读统计队列 */
    public static final String STATS_QUEUE = "rv.stats.read";

    /** routing key 规则："event." + 事件类型小写。 */
    public static String routingKey(String type) {
        return "event." + type.toLowerCase();
    }

    /** 已声明的 routing key 集合（绑定覆盖测试的断言基准）。 */
    public static Set<String> boundRoutingKeys() {
        return Set.of(
                routingKey(EventTypes.CHAPTER_READ),
                routingKey(EventTypes.CHAPTER_AUDIT_FLAGGED),
                routingKey(EventTypes.AUTHOR_AUDIT_PASSED),
                routingKey(EventTypes.AUTHOR_AUDIT_REJECTED),
                routingKey(EventTypes.COMMENT_REPLIED));
    }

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

    /** 审核通知的死信队列。 */
    @Bean
    public Queue notifyDeadQueue() {
        // 死信落此队列待人工排查，不自动丢弃
        return QueueBuilder.durable("rv.notify.audit.dlq").build();
    }

    /** 章节机审命中事件 → 通知队列（复核人消费）。 */
    @Bean
    public Binding notifyChapterFlaggedBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with(routingKey(EventTypes.CHAPTER_AUDIT_FLAGGED));
    }

    /** 作者审核通过事件 → 通知队列。 */
    @Bean
    public Binding notifyAuthorPassedBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with(routingKey(EventTypes.AUTHOR_AUDIT_PASSED));
    }

    /** 作者审核驳回事件 → 通知队列。 */
    @Bean
    public Binding notifyAuthorRejectedBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with(routingKey(EventTypes.AUTHOR_AUDIT_REJECTED));
    }

    /** 评论回复事件 → 通知队列。 */
    @Bean
    public Binding notifyReplyBinding() {
        return BindingBuilder.bind(notifyQueue()).to(eventExchange()).with(routingKey(EventTypes.COMMENT_REPLIED));
    }

    /** 阅读事件 → 统计队列。 */
    @Bean
    public Binding statsBinding() {
        return BindingBuilder.bind(statsQueue()).to(eventExchange()).with(routingKey(EventTypes.CHAPTER_READ));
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

    /**
     * 发送端 RabbitTemplate：JSON 序列化 + mandatory + 未路由消息 ERROR 日志。
     * 注意：mandatory/returns 必须直接设置在本 bean 上——本工程自定义了 RabbitTemplate，
     * application.yml 的 spring.rabbitmq.template.* 对自定义 bean 不生效。
     */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        // 发送端也走 JSON 转换器，保证收发两侧序列化对称
        template.setMessageConverter(converter);
        // 未路由消息（绑错/漏绑）触发 returns 回调：事后可见非事前兜底，ERROR 日志供运维发现
        template.setMandatory(true);
        template.setReturnsCallback(returned -> log.error(
                "Unroutable message returned: exchange={}, routingKey={}, replyCode={}, replyText={}",
                returned.getExchange(), returned.getRoutingKey(),
                returned.getReplyCode(), returned.getReplyText()));
        return template;
    }
}
