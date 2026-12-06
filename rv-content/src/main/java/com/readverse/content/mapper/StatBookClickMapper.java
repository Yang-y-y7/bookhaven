package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.StatBookClickDaily;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/** StatBookClickDaily 表 Mapper（MyBatis-Plus BaseMapper + 点击原子累加 + 区间聚合）。 */
@Mapper
public interface StatBookClickMapper extends BaseMapper<StatBookClickDaily> {

    /**
     * 当日点击原子累加：首见插入（clickCount=1），已存在则 click_count+1。
     * ON DUPLICATE KEY UPDATE 消除"查→无则插→有则改"读改写的唯一键并发冲突。
     */
    @Insert("INSERT INTO stat_book_click_daily (stat_date, book_id, click_count) "
            + "VALUES (#{statDate}, #{bookId}, 1) "
            + "ON DUPLICATE KEY UPDATE click_count = click_count + 1")
    int upsertClick(@Param("statDate") LocalDate statDate, @Param("bookId") Long bookId);

    /**
     * 区间聚合取 TopN：只含上架且未删除的书（让下架书根本不进榜），
     * 重建取数与降级查询共用本方法以保证口径一致。
     * 状态以参数传入而非 SQL 字面量，保持与 {@link com.readverse.content.constant.BookStatus} 同源。
     */
    @Select("SELECT s.book_id AS bookId, SUM(s.click_count) AS score "
            + "FROM stat_book_click_daily s "
            + "JOIN content_book b ON b.id = s.book_id AND b.status = #{status} AND b.deleted = 0 "
            + "WHERE s.stat_date >= #{fromDate} "
            + "GROUP BY s.book_id ORDER BY score DESC LIMIT #{limit}")
    List<BookClickScore> selectTopByRange(@Param("fromDate") LocalDate fromDate,
                                     @Param("status") String status,
                                     @Param("limit") int limit);
}
