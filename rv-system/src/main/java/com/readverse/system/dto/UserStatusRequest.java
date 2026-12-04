package com.readverse.system.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 用户状态变更请求体：1=启用，0=禁用。
 */
public record UserStatusRequest(@NotNull(message = "status 不能为空") Integer status) {
}
