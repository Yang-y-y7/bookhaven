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
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属书籍 ID */
    private Long bookId;
    /** 章节序号（书内唯一） */
    private Integer chapterNo;
    /** 章节标题 */
    private String title;
    /** 字数（去空白统计） */
    private Integer wordCount;
    /** 章节正文 */
    private String content;
    /** 是否 VIP 章节（解锁/权益校验） */
    private Boolean isVip;
    /** 状态：DRAFT=草稿 / PENDING_REVIEW=机审命中待复核 / PUBLISHED=已发布 */
    private String status;
    /** 发布时间 */
    private LocalDateTime publishTime;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
