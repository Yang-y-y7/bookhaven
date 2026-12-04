package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 书籍实体（content_book 表）。score/ratingCount/visitCount 等为聚合冗余字段，由评分、详情访问等链路维护。
 */
@Data
@TableName("content_book")
public class ContentBook {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private String subtitle;
    private Long authorId;
    private Long categoryId;
    private String coverUrl;
    private String intro;
    /** 状态：DRAFT 草稿 / PENDING_REVIEW 待审 / ON_SHELF 上架 / OFF_SHELF 下架 */
    private String status;
    /** 平均评分（保留 2 位） */
    private BigDecimal score;
    /** 评分人数 */
    private Integer ratingCount;
    /** 访问量（条件更新自增） */
    private Long visitCount;
    /** 总字数（章节字数汇总） */
    private Integer wordCount;
    /** 章节数 */
    private Integer chapterCount;
    /** 是否 VIP 书籍 */
    private Boolean isVip;
    private LocalDateTime publishTime;
    /** 最新章节 ID（冗余） */
    private Long lastChapterId;
    /** 最新章节标题（冗余） */
    private String lastChapterTitle;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
