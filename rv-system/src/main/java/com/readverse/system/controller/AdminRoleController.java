package com.readverse.system.controller;

import com.readverse.common.result.R;
import com.readverse.system.dto.RolePermissionsRequest;
import com.readverse.system.dto.RoleSaveRequest;
import com.readverse.system.service.SysRoleService;
import com.readverse.system.vo.RoleVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 后台角色管理接口：角色 CRUD 与权限分配，按操作细分权限点。 */
@RestController
@RequestMapping("/api/admin/roles")
@RequiredArgsConstructor
public class AdminRoleController {

    private final SysRoleService roleService;

    /** 查询全部角色及其权限 ID（权限：system:role:list）。 */
    @GetMapping
    @PreAuthorize("hasAuthority('system:role:list')")
    public R<List<RoleVO>> list() {
        return R.ok(roleService.list());
    }

    /** 创建角色（权限：system:role:add）。 */
    @PostMapping
    @PreAuthorize("hasAuthority('system:role:add')")
    public R<RoleVO> create(@Valid @RequestBody RoleSaveRequest request) {
        return R.ok(roleService.create(request));
    }

    /** 更新角色（权限：system:role:edit）。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('system:role:edit')")
    public R<RoleVO> update(@PathVariable Long id, @Valid @RequestBody RoleSaveRequest request) {
        return R.ok(roleService.update(id, request));
    }

    /** 删除角色（权限：system:role:delete）。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('system:role:delete')")
    public R<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return R.ok();
    }

    /** 为角色重新分配权限（权限：system:role:assign）。 */
    @PutMapping("/{id}/permissions")
    @PreAuthorize("hasAuthority('system:role:assign')")
    public R<Void> assignPermissions(@PathVariable Long id, @Valid @RequestBody RolePermissionsRequest request) {
        roleService.assignPermissions(id, request.permissionIds());
        return R.ok();
    }
}
