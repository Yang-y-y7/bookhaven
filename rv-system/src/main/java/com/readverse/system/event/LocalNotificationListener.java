package com.readverse.system.event;

import com.readverse.framework.mq.DomainEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 本地事件总线通知监听器（进程内消费，RabbitMQ 模式下由 MQ 监听器接管）。
 *
 * <p>AFTER_COMMIT：事务内发布的事件在提交后消费，业务回滚不产生通知；
 * fallbackExecution=true：事务外发布的事件立即消费——AFTER_COMMIT 监听器
 * 默认对事务外事件静默不调用，必须显式开启，防静默吞事件。
 * @Async：通知写入在新线程的新事务中执行（幂等日志与通知同事务）。
 */
@Component
@RequiredArgsConstructor
public class LocalNotificationListener {

    private final NotificationDispatchHandler handler;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
