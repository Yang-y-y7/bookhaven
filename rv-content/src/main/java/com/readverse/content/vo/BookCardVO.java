package com.readverse.content.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 书籍卡片视图：书库 / 首页 / 排行等列表场景通用。
 */
public record BookCardVO(
        /** 书籍 ID */
        Long id,
        /** 书名 */
        String title,
        /** 副标题 */
        String subtitle,
        /** 作者名称（联查 content_author） */
        String authorName,
        /** 分类名称（联查 content_category） */
        String categoryName,
        /** 封面图 URL */
        String coverUrl,
        /** 书籍简介 */
        String intro,
        /** 书籍状态：DRAFT / ON_SHELF / OFF_SHELF */
        String status,
        /** 平均评分（保留 2 位） */
        BigDecimal score,
        /** 评分人数 */
        Integer ratingCount,
        /** 访问量 */
        Long visitCount,
        /** 章节数 */
        Integer chapterCount,
        /** 总字数 */
        Integer wordCount,
        /** 是否 VIP 书籍 */
        Boolean isVip,
        /** 最新章节标题（冗余字段） */
        String lastChapterTitle,
        /** 最近更新时间 */
        LocalDateTime updateTime) {
}
