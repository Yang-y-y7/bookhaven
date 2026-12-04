package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 审核请求体：审核状态 + 备注。
 */
public record AuditRequest(
        @NotBlank(message = "审核状态不能为空") String status,
        String remark) {
}
