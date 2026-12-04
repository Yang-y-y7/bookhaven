package com.readverse.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 注册请求体：用户名（4-30 字符）、密码（6-32 字符）与昵称。
 */
public record RegisterRequest(
        @NotBlank(message = "用户名不能为空") @Size(min = 4, max = 30, message = "用户名长度需在 4-30 之间") String username,
        @NotBlank(message = "密码不能为空") @Size(min = 6, max = 32, message = "密码长度需在 6-32 之间") String password,
        @NotBlank(message = "昵称不能为空") @Size(max = 30, message = "昵称最多 30 个字符") String nickname) {
}
