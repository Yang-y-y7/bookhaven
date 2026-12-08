package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审核历史实体（content_audit_log 表，书籍/作者/评论通用）。
 * 留痕口径：只记异常与人工动作（机审 FLAGGED / 复核结果 / 审核动作 / 评论拒绝），
 * 机审自动通过不打历史。
 */
@Data
@TableName("content_audit_log")
public class ContentAuditLog {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 业务类型：CHAPTER / AUTHOR / COMMENT */
    private String bizType;
    /** 业务 ID（评论拒绝类固定 0——未入库无实体 id，可追溯靠 remark 摘要） */
    private Long bizId;
    /** 动作：FLAGGED / REVIEW_PASSED / REVIEW_REJECTED / PASS / REJECT / REJECTED / SYNC_REJECTED */
    private String action;
    /** 操作人（系统动作约定 0） */
    private Long operatorId;
    /** 迁移前状态 */
    private String fromStatus;
    /** 迁移后状态 */
    private String toStatus;
    /** 备注（章节命中词列表 / 驳回备注 / 评论拒绝内容摘要） */
    private String remark;
    /** 留痕时间 */
    private LocalDateTime createTime;
}
