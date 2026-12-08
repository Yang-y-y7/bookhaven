package com.readverse.content.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 书籍详情视图。
 */
public record BookDetailVO(
        /** 书籍 ID */
        Long id,
        /** 书名 */
        String title,
        /** 副标题 */
        String subtitle,
        /** 作者 ID */
        Long authorId,
        /** 作者名称 */
        String authorName,
        /** 分类 ID */
        Long categoryId,
        /** 分类名称 */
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
        /** 总字数 */
        Integer wordCount,
        /** 章节数 */
        Integer chapterCount,
        /** 是否 VIP 书籍 */
        Boolean isVip,
        /** 上架发布时间 */
        LocalDateTime publishTime,
        /** 最新章节标题（冗余字段） */
        String lastChapterTitle,
        /** 最近更新时间 */
        LocalDateTime updateTime,
        /** 可见书评数（写后随详情缓存一并失效） */
        Integer commentCount) {
}
