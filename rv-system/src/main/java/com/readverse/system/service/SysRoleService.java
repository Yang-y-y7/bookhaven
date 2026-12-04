package com.readverse.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.system.dto.RoleSaveRequest;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysRolePermission;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysRolePermissionMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.vo.RoleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 角色管理服务：角色 CRUD 与角色-权限绑定，含内置 ADMIN 角色保护。 */
@Service
@RequiredArgsConstructor
public class SysRoleService {

    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysUserRoleMapper userRoleMapper;

    /** 查询全部角色（按 sort 升序），每个角色附带其权限 ID 列表。 */
    public List<RoleVO> list() {
        return roleMapper.selectList(Wrappers.<SysRole>lambdaQuery().orderByAsc(SysRole::getSort))
                .stream().map(this::toVO).toList();
    }

    /** 创建角色：编码唯一性校验，可同时指定初始权限集。
     * @throws BizException 角色编码已存在（CONFLICT） */
    @Transactional
    public RoleVO create(RoleSaveRequest request) {
        Long exists = roleMapper.selectCount(Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, request.code()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "角色编码已存在");
        }
        SysRole role = new SysRole();
        role.setCode(request.code());
        role.setName(request.name());
        role.setDescription(request.description());
        role.setSort(request.sort() == null ? 0 : request.sort());
        role.setStatus(1);
        roleMapper.insert(role);
        if (request.permissionIds() != null) {
            replacePermissions(role.getId(), request.permissionIds());
        }
        return toVO(role);
    }

    /** 更新角色信息，内置 ADMIN 角色禁止改编码；传入权限集则整体替换。
     * @throws BizException 角色不存在 / 试图修改 ADMIN 编码 */
    @Transactional
    public RoleVO update(Long id, RoleSaveRequest request) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        // 防止误操作导致系统失去管理员角色
        if ("ADMIN".equals(role.getCode()) && !"ADMIN".equals(request.code())) {
            throw new BizException("内置管理员角色编码不可修改");
        }
        role.setCode(request.code());
        role.setName(request.name());
        role.setDescription(request.description());
        if (request.sort() != null) {
            role.setSort(request.sort());
        }
        roleMapper.updateById(role);
        if (request.permissionIds() != null) {
            replacePermissions(id, request.permissionIds());
        }
        return toVO(role);
    }

    /** 删除角色并级联清理角色-权限、用户-角色关联；ADMIN 角色禁止删除。
     * @throws BizException 试图删除内置管理员角色 */
    @Transactional
    public void delete(Long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            return;
        }
        if ("ADMIN".equals(role.getCode())) {
            throw new BizException("内置管理员角色不可删除");
        }
        roleMapper.deleteById(id);
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery().eq(SysRolePermission::getRoleId, id));
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getRoleId, id));
    }

    /** 为角色重新分配权限（整体替换语义）。 */
    @Transactional
    public void assignPermissions(Long id, List<Long> permissionIds) {
        replacePermissions(id, permissionIds);
    }

    /** 权限绑定统一入口：先删后插实现全量替换，调用方需处于事务中。 */
    private void replacePermissions(Long roleId, List<Long> permissionIds) {
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery().eq(SysRolePermission::getRoleId, roleId));
        for (Long permissionId : permissionIds) {
            SysRolePermission relation = new SysRolePermission();
            relation.setRoleId(roleId);
            relation.setPermissionId(permissionId);
            rolePermissionMapper.insert(relation);
        }
    }

    /** 实体转 VO，附带权限 ID 列表供前端回显勾选状态。 */
    private RoleVO toVO(SysRole role) {
        List<Long> permissionIds = rolePermissionMapper.selectList(Wrappers.<SysRolePermission>lambdaQuery()
                        .eq(SysRolePermission::getRoleId, role.getId()))
                .stream().map(SysRolePermission::getPermissionId).toList();
        return new RoleVO(role.getId(), role.getCode(), role.getName(), role.getDescription(),
                role.getStatus(), role.getSort(), permissionIds);
    }
}
