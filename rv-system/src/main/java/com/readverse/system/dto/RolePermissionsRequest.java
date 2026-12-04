package com.readverse.system.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 角色权限分配请求体：目标权限 ID 全量列表。
 */
public record RolePermissionsRequest(@NotNull(message = "permissionIds 不能为空") List<Long> permissionIds) {
}
