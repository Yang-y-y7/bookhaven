package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 审核历史视图对象（管理端历史抽屉 / audit-logs 查询）。
 */
public record AuditLogVO(Long id, String bizType, Long bizId, String action,
                         Long operatorId, String fromStatus, String toStatus,
                         String remark, LocalDateTime createTime) {
}
