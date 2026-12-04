package com.readverse.content.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 阅读进度视图。
 */
public record ReadRecordVO(
        Long bookId,
        Long chapterId,
        Integer chapterNo,
        BigDecimal progress,
        Integer readSeconds,
        LocalDateTime updateTime) {
}
