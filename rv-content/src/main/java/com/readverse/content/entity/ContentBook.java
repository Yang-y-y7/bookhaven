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
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 书名 */
    private String title;
    /** 副标题 */
    private String subtitle;
    /** 作者 ID */
    private Long authorId;
    /** 分类 ID */
    private Long categoryId;
    /** 封面图 URL */
    private String coverUrl;
    /** 书籍简介 */
    private String intro;
    /** 状态：DRAFT 草稿 / ON_SHELF 上架 / OFF_SHELF 下架（publish 为唯一上架通道） */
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
    /** 上架发布时间 */
    private LocalDateTime publishTime;
    /** 最新章节 ID（冗余） */
    private Long lastChapterId;
    /** 最新章节标题（冗余） */
    private String lastChapterTitle;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
