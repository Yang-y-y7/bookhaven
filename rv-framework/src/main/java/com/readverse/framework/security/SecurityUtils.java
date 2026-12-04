package com.readverse.framework.security;

import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 安全上下文工具类：从 SecurityContext 取当前登录用户的静态门面。
 * 业务代码统一经由这里获取身份，避免直接耦合 SecurityContextHolder。
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    /** 取当前登录用户，未认证返回 null。 */
    public static LoginUser getLoginUserOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        // pattern matching 判 principal 类型：匿名请求 principal 是字符串 "anonymousUser"，直接返回 null
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser;
        }
        return null;
    }

    /** 取当前登录用户，未认证抛 UNAUTHORIZED 业务异常。 */
    public static LoginUser getLoginUser() {
        LoginUser loginUser = getLoginUserOrNull();
        if (loginUser == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return loginUser;
    }

    /** 取当前用户 ID，未认证返回 null（限流等场景用）。 */
    public static Long getUserIdOrNull() {
        LoginUser loginUser = getLoginUserOrNull();
        return loginUser == null ? null : loginUser.getId();
    }

    /** 取当前用户 ID，未认证抛 UNAUTHORIZED。 */
    public static Long requireUserId() {
        return getLoginUser().getId();
    }

    /** 当前请求是否已认证。 */
    public static boolean isAuthenticated() {
        return getLoginUserOrNull() != null;
    }
}
