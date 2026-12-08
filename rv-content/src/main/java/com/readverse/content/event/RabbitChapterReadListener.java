// 内容域章节阅读事件处理包
package com.readverse.content.event;

import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.RabbitConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 章节阅读事件监听器（常驻，断连自动重连）。
 * 与本地监听器共用 ChapterReadStatsHandler，业务逻辑只有一份；
 * 发布端保证每条事件只走一条通道（MQ 成功则不 publishEvent），无双路径重复。
 */
@Component
@RequiredArgsConstructor
public class RabbitChapterReadListener {

    // 统计逻辑处理器，与本地监听器共用一份
    private final ChapterReadStatsHandler handler;

    // 消费统计队列：跨进程解耦，事件由 ReadingService 发布端投递
    // 监听统计队列（队列名取自配置常量）
    // MQ 消息回调入口
    @RabbitListener(queues = RabbitConfig.STATS_QUEUE)
    public void onEvent(DomainEvent event) {
        // 委托给统一统计 Handler（与本地通道共用同一份业务）
        handler.handle(event);
    }
}
