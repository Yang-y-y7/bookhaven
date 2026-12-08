// 内容域章节阅读事件处理包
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

    // 统计逻辑处理器，与 MQ 监听器共用一份
    private final ChapterReadStatsHandler handler;

    // 仅业务事务提交后消费，回滚不产生统计；不加 @Async 保持同线程
    // 本地阅读事件回调入口
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEvent(DomainEvent event) {
        try {
            // 委托给统一统计 Handler
            handler.handle(event);
        } catch (Exception e) {
            // 统计异常兜底：只记日志绝不抛出，避免影响已提交的业务事务
            log.error("Chapter read stats failed, event={}", event == null ? null : event.eventId(), e);
        }
    }
}
