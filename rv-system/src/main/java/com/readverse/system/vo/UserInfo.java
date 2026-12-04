package com.readverse.system.vo;

import java.util.Set;

/**
 * 当前用户信息：含角色编码与权限编码集合，供前端按钮级鉴权。
 */
public record UserInfo(
        Long id,
        String username,
        String nickname,
        String avatar,
        Set<String> roles,
        Set<String> permissions) {
}
