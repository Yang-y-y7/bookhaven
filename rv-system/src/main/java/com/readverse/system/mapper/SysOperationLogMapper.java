package com.readverse.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.system.entity.SysOperationLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 操作日志表 Mapper。 */
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {
}
