package com.readverse.content.vo;

/**
 * 章节详情视图：正文 + 上下章导航 + cached 标记（缓存命中验证用）。
 */
public record ChapterDetailVO(
        Long id,
        Long bookId,
        String bookTitle,
        Integer chapterNo,
        String title,
        String content,
        Boolean isVip,
        Integer wordCount,
        Long prevChapterId,
        Long nextChapterId,
        Boolean cached) {
}
