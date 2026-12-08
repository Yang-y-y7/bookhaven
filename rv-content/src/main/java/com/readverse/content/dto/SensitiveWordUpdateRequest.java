package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 敏感词启停请求体。
 */
public record SensitiveWordUpdateRequest(
        /** 启停状态：1=启用参与扫描，0=停用 */
        @NotNull(message = "启停状态不能为空") Integer enabled) {
}
