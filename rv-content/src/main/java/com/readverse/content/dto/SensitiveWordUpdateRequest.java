package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 敏感词启停请求体。
 */
public record SensitiveWordUpdateRequest(
        @NotNull(message = "启停状态不能为空") Integer enabled) {
}
