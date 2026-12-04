package com.readverse.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.system.entity.SysPermission;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 权限 / 菜单表 Mapper。 */
public interface SysPermissionMapper extends BaseMapper<SysPermission> {
}
