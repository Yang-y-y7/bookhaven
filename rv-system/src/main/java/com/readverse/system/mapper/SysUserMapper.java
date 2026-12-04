package com.readverse.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.system.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 用户表 Mapper（MyBatis-Plus BaseMapper，无自定义 SQL）。 */
public interface SysUserMapper extends BaseMapper<SysUser> {
}
