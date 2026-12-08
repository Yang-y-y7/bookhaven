package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 审核历史视图对象（管理端历史抽屉 / audit-logs 查询）。
 */
public record AuditLogVO(
        /** 留痕记录 ID */
        Long id,
        /** 业务类型：CHAPTER / AUTHOR / COMMENT */
        String bizType,
        /** 业务 ID（评论拒绝类为 0） */
        Long bizId,
        /** 动作：FLAGGED / REVIEW_PASSED / REVIEW_REJECTED / PASS / REJECT 等 */
        String action,
        /** 操作人 ID（系统动作为 0） */
        Long operatorId,
        /** 迁移前状态 */
        String fromStatus,
        /** 迁移后状态 */
        String toStatus,
        /** 备注：命中词列表 / 驳回原因 / 内容摘要 */
        String remark,
        /** 留痕时间 */
        LocalDateTime createTime) {
}
