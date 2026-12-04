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
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long bookId;
    /** 评分 1~5 */
    private Integer score;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
