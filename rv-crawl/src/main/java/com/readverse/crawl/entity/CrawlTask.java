package com.readverse.crawl.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 同步任务实体（crawl_task 表）。state 构成任务状态机：PENDING → RUNNING → SUCCESS / FAILED。
 */
@Data
@TableName("crawl_task")
public class CrawlTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sourceId;
    /** 任务类型：FULL 全量 / CHAPTER 单书章节增量 */
    private String taskType;
    /** 增量任务的目标书籍 ID（全量任务为空） */
    private Long bookId;
    /** 任务状态：PENDING / RUNNING / SUCCESS / FAILED / RETRYING */
    private String state;
    /** 已重试次数 */
    private Integer retryTimes;
    /** 最大重试次数（默认 3） */
    private Integer maxRetry;
    /** 增量同步游标（预留） */
    private String syncCursor;
    /** 执行结果摘要 */
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
