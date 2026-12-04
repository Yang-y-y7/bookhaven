package com.readverse.content.event;

import com.readverse.framework.mq.DomainEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 本地事件总线监听器（rv.mq.enabled=false 默认模式）：进程内消费章节阅读事件。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "false", matchIfMissing = true)
public class LocalChapterReadListener {

    private final ChapterReadStatsHandler handler;

    /** Spring 进程内事件监听：同步调用统计 Handler，无网络开销。 */
    @EventListener
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
