package com.readverse.system.controller;

import com.readverse.common.result.R;
import com.readverse.system.service.SysPermissionService;
import com.readverse.system.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 权限 / 菜单查询接口：分别提供全量权限树与按用户过滤的动态菜单。 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminPermissionController {

    private final SysPermissionService permissionService;

    /** 全量菜单/权限树，供角色授权界面勾选（权限：system:permission:list）。 */
    @GetMapping("/permissions/tree")
    @PreAuthorize("hasAuthority('system:permission:list')")
    public R<List<MenuVO>> tree() {
        return R.ok(permissionService.allMenuTree());
    }

    /** 当前用户的动态菜单树（前端侧边栏数据源，仅要求登录）。 */
    @GetMapping("/menus")
    public R<List<MenuVO>> menus() {
        return R.ok(permissionService.menuTree());
    }
}
