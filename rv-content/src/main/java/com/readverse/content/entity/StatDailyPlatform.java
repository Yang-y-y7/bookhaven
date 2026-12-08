package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 平台日统计实体（stat_daily_platform 表）：由 CHAPTER_READ 等事件异步聚合写入。
 */
@Data
@TableName("stat_daily_platform")
public class StatDailyPlatform {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 统计日期 */
    private LocalDate statDate;
    /** 新增用户数 */
    private Integer newUsers;
    /** 活跃用户数 */
    private Integer activeUsers;
    /** 阅读次数 */
    private Integer readCount;
    /** 新增书籍数 */
    private Integer newBooks;
    /** 采集成功率 */
    private BigDecimal crawlSuccessRate;
}
