package com.readverse.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.system.entity.SysUserRole;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 用户-角色关联表 Mapper。 */
public interface SysUserRoleMapper extends BaseMapper<SysUserRole> {
}
