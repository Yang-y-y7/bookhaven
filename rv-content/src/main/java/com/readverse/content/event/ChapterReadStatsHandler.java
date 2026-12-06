package com.readverse.content.event;

import com.readverse.content.mapper.StatDailyBookMapper;
import com.readverse.content.mapper.StatDailyPlatformMapper;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * 章节阅读统计 Handler：消费 CHAPTER_READ 事件，按天聚合写入书籍日统计与平台日统计表。

 * 业务与传输方式解耦：本地事件总线和 RabbitMQ 监听器共用本 Handler。
 * 统计口径：当日首次记录插入（readCount=1、uniqueReaders=1），后续 readCount 原子累加
 * （ON DUPLICATE KEY UPDATE，消除读改写的唯一键并发冲突）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChapterReadStatsHandler {

    private final StatDailyBookMapper statDailyBookMapper;
    private final StatDailyPlatformMapper statDailyPlatformMapper;

    /**
     * 处理 CHAPTER_READ 阅读事件，按天原子累加书籍日统计与平台日统计。
     *
     * @param event 阅读领域事件，需为 CHAPTER_READ 类型且携带 bizId（书籍 ID）
     */
    public void handle(DomainEvent event) {
        // 防御性校验：空事件 / 非阅读类型 / 缺书籍 ID 一律忽略，不进入统计
        if (event == null || !EventTypes.CHAPTER_READ.equals(event.type()) || event.bizId() == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        // 书籍日统计：当日首见插入，后续原子累加（唯一键 stat_date + book_id 兜底并发）
        statDailyBookMapper.upsertDailyRead(today, event.bizId());
        // 平台日统计：同口径累加
        statDailyPlatformMapper.upsertDailyRead(today);
        log.debug("Stat event consumed for book {}", event.bizId());
    }
}
