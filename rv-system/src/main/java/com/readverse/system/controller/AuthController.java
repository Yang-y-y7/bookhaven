package com.readverse.system.controller;

import com.readverse.common.result.R;
import com.readverse.system.dto.LoginRequest;
import com.readverse.system.dto.PasswordChangeRequest;
import com.readverse.system.dto.RefreshRequest;
import com.readverse.system.dto.RegisterRequest;
import com.readverse.system.service.AuthService;
import com.readverse.system.vo.LoginResponse;
import com.readverse.system.vo.UserInfo;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录、注册、Token 刷新、登出、当前用户、修改密码。
 * 全部为公开或仅需登录的接口，不做细粒度权限控制。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 用户名密码登录，成功返回双 Token 与用户信息。 */
    @PostMapping("/login")
    public R<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return R.ok(authService.login(request));
    }

    /** 注册新用户（默认绑定 READER 角色），返回用户信息。 */
    @PostMapping("/register")
    public R<UserInfo> register(@Valid @RequestBody RegisterRequest request) {
        return R.ok(authService.register(request));
    }

    /** 使用 Refresh Token 换取新的 Access + Refresh Token 对。 */
    @PostMapping("/refresh")
    public R<LoginResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return R.ok(authService.refresh(request.refreshToken()));
    }

    /**
     * 登出：从请求头取 Access Token、请求体取 Refresh Token，
     * 两者都从 TokenStore 移除；请求体可为空。
     */
    @PostMapping("/logout")
    public R<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization,
                          @RequestBody(required = false) RefreshRequest request) {
        String accessToken = null;
        if (authorization != null && authorization.startsWith("Bearer ")) {
            accessToken = authorization.substring(7);
        }
        authService.logout(accessToken, request == null ? null : request.refreshToken());
        return R.ok();
    }

    /** 查询当前登录用户的角色与权限信息。 */
    @GetMapping("/me")
    public R<UserInfo> me() {
        return R.ok(authService.currentUser());
    }

    /** 修改当前登录用户密码（需校验旧密码）。 */
    @PutMapping("/password")
    public R<Void> changePassword(@Valid @RequestBody PasswordChangeRequest request) {
        authService.changePassword(request);
        return R.ok();
    }
}
