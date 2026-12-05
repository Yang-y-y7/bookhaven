package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 敏感词新增请求体。
 */
public record SensitiveWordAddRequest(
        @NotBlank(message = "敏感词不能为空") String word) {
}
