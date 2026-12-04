package com.readverse.content.event;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.entity.StatDailyBook;
import com.readverse.content.entity.StatDailyPlatform;
import com.readverse.content.mapper.StatDailyBookMapper;
import com.readverse.content.mapper.StatDailyPlatformMapper;
import com.readverse.framework.mq.DomainEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;

@Slf4j
/**
 * 章节阅读统计 Handler：消费 CHAPTER_READ 事件，按天聚合写入书籍日统计与平台日统计表。

业务与传输方式解耦：本地事件总线和 RabbitMQ 监听器共用本 Handler，
统计口径为当日首次记录插入、后续累加 readCount。
 */
@Service
@RequiredArgsConstructor
public class ChapterReadStatsHandler {

    private final StatDailyBookMapper statDailyBookMapper;
    private final StatDailyPlatformMapper statDailyPlatformMapper;

    /**
     * 处理 CHAPTER_READ 阅读事件，按天聚合写入书籍日统计与平台日统计表。
     *
     * <p>统计口径：当日首次出现某书/平台记录时插入（readCount 置 1），
     * 后续事件在同一条记录上 readCount 累加，而非每次新增记录。
     * 本方法由本地事件总线与 RabbitMQ 两种监听器共用，与传输方式解耦。
     *
     * @param event 阅读领域事件，需为 CHAPTER_READ 类型且携带 bizId（书籍 ID）
     */
    public void handle(DomainEvent event) {
        // 防御性校验：空事件 / 非阅读类型 / 缺书籍 ID 一律忽略，不进入统计
        if (event == null || !"CHAPTER_READ".equals(event.type()) || event.bizId() == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        // 书籍日统计：按「日期 + 书籍」查询，不存在则初始化一条并首发 readCount，存在则 +1
        StatDailyBook daily = statDailyBookMapper.selectOne(Wrappers.<StatDailyBook>lambdaQuery()
                .eq(StatDailyBook::getStatDate, today)
                .eq(StatDailyBook::getBookId, event.bizId()));
        if (daily == null) {
            daily = new StatDailyBook();
            daily.setStatDate(today);
            daily.setBookId(event.bizId());
            daily.setReadCount(1);
            // 首次阅读视同一位当日去重读者
            daily.setUniqueReaders(1);
            daily.setFavoriteCount(0);
            daily.setScoreAvg(BigDecimal.ZERO);
            statDailyBookMapper.insert(daily);
        } else {
            daily.setReadCount(daily.getReadCount() + 1);
            statDailyBookMapper.updateById(daily);
        }

        // 平台日统计：按「日期」查询唯一一条全局汇总，逻辑同上
        StatDailyPlatform platform = statDailyPlatformMapper.selectOne(Wrappers.<StatDailyPlatform>lambdaQuery()
                .eq(StatDailyPlatform::getStatDate, today));
        if (platform == null) {
            platform = new StatDailyPlatform();
            platform.setStatDate(today);
            platform.setNewUsers(0);
            platform.setActiveUsers(1);
            platform.setReadCount(1);
            platform.setNewBooks(0);
            platform.setCrawlSuccessRate(BigDecimal.ZERO);
            statDailyPlatformMapper.insert(platform);
        } else {
            platform.setReadCount(platform.getReadCount() + 1);
            statDailyPlatformMapper.updateById(platform);
        }
        log.debug("Stat event consumed for book {}", event.bizId());
    }
}