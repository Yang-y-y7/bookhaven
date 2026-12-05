package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.StatDailyPlatform;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

@Mapper
/** StatDailyPlatform 表 Mapper（MyBatis-Plus BaseMapper + 统计原子 upsert）。 */
public interface StatDailyPlatformMapper extends BaseMapper<StatDailyPlatform> {

    /**
     * 平台当日阅读数原子累加：首日插入（readCount=1、activeUsers=1），存在则 read_count+1。
     * 与既有行为一致：update 路径仅累加阅读数，active_users 维持当日首见值。
     */
    @Insert("INSERT INTO stat_daily_platform (stat_date, read_count, active_users, new_users, new_books, crawl_success_rate) "
            + "VALUES (#{statDate}, 1, 1, 0, 0, 0) "
            + "ON DUPLICATE KEY UPDATE read_count = read_count + 1")
    int upsertDailyRead(@Param("statDate") LocalDate statDate);
}
