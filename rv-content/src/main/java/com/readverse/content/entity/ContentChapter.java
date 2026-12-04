package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 章节实体（content_chapter 表）。(book_id, chapter_no) 唯一，正文为纯文本，详情读取走三级缓存防护链。
 */
@Data
@TableName("content_chapter")
public class ContentChapter {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long bookId;
    /** 章节序号（书内唯一） */
    private Integer chapterNo;
    private String title;
    /** 字数（去空白统计） */
    private Integer wordCount;
    /** 章节正文 */
    private String content;
    /** 是否 VIP 章节（解锁/权益校验） */
    private Boolean isVip;
    /** 状态：PUBLISHED=已发布 */
    private String status;
    private LocalDateTime publishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
