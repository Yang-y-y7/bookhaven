package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 阅读进度实体（reader_read_record 表）：(user_id, book_id) 一书一条，保存续读位置。
 */
@Data
@TableName("reader_read_record")
public class ReaderReadRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long bookId;
    /** 当前阅读章节 ID */
    private Long chapterId;
    /** 当前章节序号 */
    private Integer chapterNo;
    /** 阅读进度（百分比） */
    private BigDecimal progress;
    /** 累计阅读秒数 */
    private Integer readSeconds;
    private LocalDateTime updateTime;
}
