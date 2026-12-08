package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 书籍日统计实体（stat_daily_book 表）：由 CHAPTER_READ 事件异步聚合写入。
 */
@Data
@TableName("stat_daily_book")
public class StatDailyBook {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 统计日期 */
    private LocalDate statDate;
    /** 被统计书籍 ID */
    private Long bookId;
    /** 当日阅读次数 */
    private Integer readCount;
    /** 当日去重读者数 */
    private Integer uniqueReaders;
    /** 收藏数 */
    private Integer favoriteCount;
    /** 当日均分 */
    private BigDecimal scoreAvg;
}
