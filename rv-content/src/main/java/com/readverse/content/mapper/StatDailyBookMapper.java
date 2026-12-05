package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.StatDailyBook;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

@Mapper
/** StatDailyBook 表 Mapper（MyBatis-Plus BaseMapper + 统计原子 upsert）。 */
public interface StatDailyBookMapper extends BaseMapper<StatDailyBook> {

    /**
     * 当日阅读数原子累加：首日插入（readCount=1、uniqueReaders=1），存在则 read_count+1。
     * ON DUPLICATE KEY UPDATE 消除"查→无则插→有则改"读改写的唯一键并发冲突。
     */
    @Insert("INSERT INTO stat_daily_book (stat_date, book_id, read_count, unique_readers, favorite_count, score_avg) "
            + "VALUES (#{statDate}, #{bookId}, 1, 1, 0, 0) "
            + "ON DUPLICATE KEY UPDATE read_count = read_count + 1")
    int upsertDailyRead(@Param("statDate") LocalDate statDate, @Param("bookId") Long bookId);
}
