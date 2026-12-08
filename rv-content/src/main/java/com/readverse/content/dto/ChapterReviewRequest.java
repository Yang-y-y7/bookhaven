package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 章节复核请求体：放行（APPROVE）或驳回（REJECT），驳回必须填写备注。
 */
public record ChapterReviewRequest(
        /** 复核动作：APPROVE 放行 / REJECT 驳回 */
        @NotBlank(message = "复核动作不能为空")
        @Pattern(regexp = "APPROVE|REJECT", message = "复核动作仅支持 APPROVE / REJECT")
        String action,
        /** 复核备注：驳回时必填，留痕写入 content_audit_log.remark */
        String remark) {
}
