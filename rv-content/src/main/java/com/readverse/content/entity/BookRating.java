package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书籍评分实体（book_rating 表）。(user_id, book_id) 一人一条，可重复修改评分。
 */
@Data
@TableName("book_rating")
public class BookRating {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 评分用户 ID */
    private Long userId;
    /** 被评书籍 ID */
    private Long bookId;
    /** 评分 1~5 */
    private Integer score;
    /** 首次评分时间 */
    private LocalDateTime createTime;
    /** 最近一次修改评分时间 */
    private LocalDateTime updateTime;
}
