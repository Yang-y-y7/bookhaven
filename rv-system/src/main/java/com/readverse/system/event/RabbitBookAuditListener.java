package com.readverse.system.event;

import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.RabbitConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 监听器：从通知队列消费书籍审核事件。
 *
 * <p>仅当 rv.mq.enabled=true 时注册，与本地监听器互斥，
 * 两者最终都委托 {@link BookAuditNotificationHandler} 处理。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "true")
public class RabbitBookAuditListener {

    private final BookAuditNotificationHandler handler;

    /** 监听 RabbitMQ 通知队列，收到消息后转发给统一的业务 Handler。 */
    @RabbitListener(queues = RabbitConfig.NOTIFY_QUEUE)
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
