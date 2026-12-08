package com.readverse.content.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 阅读进度视图。
 */
public record ReadRecordVO(
        /** 书籍 ID */
        Long bookId,
        /** 当前阅读章节 ID */
        Long chapterId,
        /** 当前章节序号 */
        Integer chapterNo,
        /** 阅读进度百分比 */
        BigDecimal progress,
        /** 累计阅读秒数 */
        Integer readSeconds,
        /** 最近一次更新进度时间 */
        LocalDateTime updateTime) {
}
