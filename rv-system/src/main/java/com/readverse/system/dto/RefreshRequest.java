package com.readverse.system.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Token 刷新 / 登出请求体：携带 Refresh Token。
 */
public record RefreshRequest(@NotBlank(message = "refreshToken 不能为空") String refreshToken) {
}
