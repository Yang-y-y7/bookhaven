package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内通知实体（sys_notify 表）。
 * 由审核结果等业务事件触发写入，面向管理端用户展示。
 */
@Data
@TableName("sys_notify")
public class SysNotify {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 接收人用户 ID */
    private Long receiverId;
    /** 通知类型，如 BOOK_AUDIT（书籍审核结果） */
    private String type;
    private String title;
    private String content;
    /** 关联业务 ID（如书籍 ID），供前端跳转详情 */
    private Long bizId;
    /** 是否已读 */
    private Boolean isRead;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
