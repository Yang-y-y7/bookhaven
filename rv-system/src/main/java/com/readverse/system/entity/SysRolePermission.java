package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 角色-权限关联实体（sys_role_permission 表）。
 * 多对多中间表，一条记录表示某角色拥有某权限。
 */
@Data
@TableName("sys_role_permission")
public class SysRolePermission {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 角色 ID */
    private Long roleId;
    /** 权限 ID */
    private Long permissionId;
}
