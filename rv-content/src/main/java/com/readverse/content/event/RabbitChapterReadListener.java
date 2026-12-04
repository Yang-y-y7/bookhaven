package com.readverse.content.event;

import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.RabbitConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 监听器（rv.mq.enabled=true）：从统计队列消费章节阅读事件，与本地监听器互斥。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.mq.enabled", havingValue = "true")
public class RabbitChapterReadListener {

    private final ChapterReadStatsHandler handler;

    /** 消费统计队列：跨进程解耦，事件由 BookService/ReadingService 发布端投递。 */
    @RabbitListener(queues = RabbitConfig.STATS_QUEUE)
    public void onEvent(DomainEvent event) {
        handler.handle(event);
    }
}
