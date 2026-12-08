package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 审核请求体：审核状态 + 备注。
 */
public record AuditRequest(
        /** 目标审核状态：APPROVED 通过 / REJECTED 驳回 */
        @NotBlank(message = "审核状态不能为空") String status,
        /** 审核备注：驳回时填写原因，留痕写入 content_audit_log.remark */
        String remark) {
}
