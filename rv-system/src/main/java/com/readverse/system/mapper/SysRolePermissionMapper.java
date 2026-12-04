package com.readverse.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.system.entity.SysRolePermission;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 角色-权限关联表 Mapper。 */
public interface SysRolePermissionMapper extends BaseMapper<SysRolePermission> {
}
