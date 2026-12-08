package com.readverse.content.vo;

/**
 * 章节详情视图：正文 + 上下章导航 + cached 标记（缓存命中验证用）。
 */
public record ChapterDetailVO(
        /** 章节 ID */
        Long id,
        /** 所属书籍 ID */
        Long bookId,
        /** 书名（详情页展示） */
        String bookTitle,
        /** 章节序号 */
        Integer chapterNo,
        /** 章节标题 */
        String title,
        /** 章节正文 */
        String content,
        /** 是否 VIP 章节 */
        Boolean isVip,
        /** 字数（去空白统计） */
        Integer wordCount,
        /** 上一章 ID，无上一章为 null */
        Long prevChapterId,
        /** 下一章 ID，无下一章为 null */
        Long nextChapterId,
        /** 本次是否命中缓存，供链路验证与压测观察 */
        Boolean cached) {
}
