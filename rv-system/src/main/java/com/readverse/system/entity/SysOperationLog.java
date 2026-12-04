package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志实体（sys_operation_log 表）。
 * 记录管理端关键操作，用于审计追溯。
 */
@Data
@TableName("sys_operation_log")
public class SysOperationLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 操作人用户 ID */
    private Long userId;
    /** 业务模块名 */
    private String module;
    /** 操作动作描述 */
    private String action;
    /** HTTP 方法 */
    private String method;
    /** 请求路径 */
    private String uri;
    /** 客户端 IP */
    private String ip;
    /** 请求参数（JSON） */
    private String params;
    /** 操作结果（成功/失败） */
    private String result;
    /** 耗时（毫秒） */
    private Long costMs;
    private LocalDateTime createTime;
}
