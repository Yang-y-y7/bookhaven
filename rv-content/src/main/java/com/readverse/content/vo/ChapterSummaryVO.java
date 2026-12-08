package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 章节摘要：目录展示用。
 */
public record ChapterSummaryVO(
        /** 章节 ID */
        Long id,
        /** 章节序号 */
        Integer chapterNo,
        /** 章节标题 */
        String title,
        /** 是否 VIP 章节 */
        Boolean isVip,
        /** 字数（去空白统计） */
        Integer wordCount,
        /** 发布时间 */
        LocalDateTime publishTime) {
}
