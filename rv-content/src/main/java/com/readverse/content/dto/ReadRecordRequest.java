package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 阅读进度上报请求体。
 */
public record ReadRecordRequest(
        /** 书籍 ID */
        @NotNull(message = "书籍不能为空") Long bookId,
        /** 当前阅读章节 ID */
        @NotNull(message = "章节不能为空") Long chapterId,
        /** 当前章节序号 */
        Integer chapterNo,
        /** 阅读进度百分比 */
        BigDecimal progress,
        /** 累计阅读秒数 */
        Integer readSeconds) {
}
