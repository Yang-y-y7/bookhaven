package com.readverse.system.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 用户角色分配请求体：目标角色 ID 全量列表。
 */
public record UserRoleRequest(@NotNull(message = "roleIds 不能为空") List<Long> roleIds) {
}
