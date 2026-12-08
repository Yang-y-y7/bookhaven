package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 按日详情页点击事实（stat_book_click_daily 表）：详情页链路直写，是热榜窗口榜的可重建数据源。
 *
 * <p>与 {@link StatDailyBook} 的 readCount 语义正交——后者是阅读进度保存触发的阅读行为次数，
 * 本表是详情页 PV（点开不读 / 书架续读两个方向都不重合）。
 */
@Data
@TableName("stat_book_click_daily")
public class StatBookClickDaily {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 统计日期 */
    private LocalDate statDate;
    /** 被点击书籍 ID */
    private Long bookId;
    /** 当日详情页点击次数 */
    private Integer clickCount;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
