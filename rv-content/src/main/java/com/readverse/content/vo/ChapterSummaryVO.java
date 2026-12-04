package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 章节摘要：目录展示用。
 */
public record ChapterSummaryVO(
        Long id,
        Integer chapterNo,
        String title,
        Boolean isVip,
        Integer wordCount,
        LocalDateTime publishTime) {
}
