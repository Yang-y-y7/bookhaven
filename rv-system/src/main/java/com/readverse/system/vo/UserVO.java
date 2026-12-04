package com.readverse.system.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户管理列表视图对象：含角色编码列表与最近登录时间。
 */
public record UserVO(
        Long id,
        String username,
        String nickname,
        String avatar,
        String email,
        String phone,
        Integer status,
        LocalDateTime lastLoginTime,
        LocalDateTime createTime,
        List<String> roles) {
}
