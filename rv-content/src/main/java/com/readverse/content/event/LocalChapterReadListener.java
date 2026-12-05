package com.readverse.content.event;

import com.readverse.framework.mq.DomainEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 本地章节阅读事件监听器：事务提交后同线程消费（不加 @Async，不引入并发竞态）。
 * Handler 异常内部消化——统计失败不回滚阅读进度保存的业务事务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalChapterReadListener {

    private final ChapterReadStatsHandler handler;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEvent(DomainEvent event) {
        try {
            handler.handle(event);
        } catch (Exception e) {
            log.error("Chapter read stats failed, event={}", event == null ? null : event.eventId(), e);
        }
    }
}
