package com.readverse.system.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * 角色创建 / 更新请求体；permissionIds 为可选的初始权限集。
 */
public record RoleSaveRequest(
        @NotBlank(message = "角色编码不能为空") String code,
        @NotBlank(message = "角色名称不能为空") String name,
        String description,
        Integer sort,
        List<Long> permissionIds) {
}
