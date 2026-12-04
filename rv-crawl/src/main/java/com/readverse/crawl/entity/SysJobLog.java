package com.readverse.crawl.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 作业日志实体（sys_job_log 表）：每次任务执行一条，记录耗时与成功/失败计数。
 */
@Data
@TableName("sys_job_log")
public class SysJobLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 作业名称（如 FULLSyncJob） */
    private String jobName;
    /** 执行状态：SUCCESS / FAILED / RUNNING */
    private String state;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    /** 耗时（毫秒） */
    private Long costMs;
    /** 成功条数 */
    private Integer successCount;
    /** 失败条数 */
    private Integer failCount;
    private String message;
    private LocalDateTime createTime;
}
