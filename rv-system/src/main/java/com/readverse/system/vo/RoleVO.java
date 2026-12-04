package com.readverse.system.vo;

import java.util.List;

/**
 * 角色视图对象：附带权限 ID 列表供授权界面回显勾选。
 */
public record RoleVO(
        Long id,
        String code,
        String name,
        String description,
        Integer status,
        Integer sort,
        List<Long> permissionIds) {
}
