package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书架实体（reader_bookshelf 表）。保存最近阅读章节用于书架展示续读入口。
 */
@Data
@TableName("reader_bookshelf")
public class ReaderBookshelf {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long bookId;
    /** 最近阅读章节 ID */
    private Long lastChapterId;
    /** 最近阅读章节序号 */
    private Integer lastChapterNo;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
