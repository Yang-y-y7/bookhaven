package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.ReaderPointsLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
/** ReaderPointsLog 表 Mapper（MyBatis-Plus BaseMapper）。 */
public interface ReaderPointsLogMapper extends BaseMapper<ReaderPointsLog> {

    /** 单人流水求和：对账修正时算出"应有余额"（无流水时为 0）。 */
    @Select("SELECT COALESCE(SUM(change_amount), 0) FROM reader_points_log WHERE user_id = #{userId}")
    int sumChangeAmount(@Param("userId") Long userId);
}
