package com.readverse.system.event;

import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.RabbitConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 通知监听器：从通知队列消费审核/回复类事件（常驻，断连自动重连）。
 * 与本地监听器共用 NotificationDispatchHandler，业务逻辑只有一份；
 * 发布端保证每条事件只走一条通道（MQ 成功则不 publishEvent），无双路径重复。
 */
@Component
@RequiredArgsConstructor
public class RabbitNotificationListener {

    private final NotificationDispatchHandler handler;

    @RabbitListener(queues = RabbitConfig.NOTIFY_QUEUE)
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
