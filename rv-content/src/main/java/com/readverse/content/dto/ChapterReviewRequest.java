package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 章节复核请求体：放行（APPROVE）或驳回（REJECT），驳回必须填写备注。
 */
public record ChapterReviewRequest(
        @NotBlank(message = "复核动作不能为空")
        @Pattern(regexp = "APPROVE|REJECT", message = "复核动作仅支持 APPROVE / REJECT")
        String action,
        String remark) {
}
