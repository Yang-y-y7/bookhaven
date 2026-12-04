package com.readverse.system.vo;

/**
 * 登录 / 刷新成功响应：双 Token、有效期（秒）与用户信息。
 */
public record LoginResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        UserInfo user) {
}
