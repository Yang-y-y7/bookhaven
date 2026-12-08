// 系统域通知事件处理包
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

    // 统一分发逻辑，与本地监听器共用一份
    private final NotificationDispatchHandler handler;

    // 监听通知队列（队列名取自配置常量）
    // MQ 消息回调入口
    @RabbitListener(queues = RabbitConfig.NOTIFY_QUEUE)
    public void onEvent(DomainEvent event) {
        // 委托给统一分发 Handler
        handler.handle(event);
    }
}
