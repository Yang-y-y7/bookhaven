package com.readverse.system.event;

import com.readverse.framework.mq.DomainEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 本地事件总线监听器：进程内消费书籍审核事件。
 *
 * <p>默认模式（rv.mq.enabled=false 或未配置）下启用，
 * 无需任何外部消息中间件即可演示异步链路。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "false", matchIfMissing = true)
public class LocalBookAuditListener {

    private final BookAuditNotificationHandler handler;

    /** 监听进程内 DomainEvent，转发给统一的业务 Handler。 */
    @EventListener
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
