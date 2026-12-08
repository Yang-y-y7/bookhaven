package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 章节新增 / 更新请求体（正文、VIP 标记等）。
 * 注意：不含状态字段——章节状态只能由机审与复核动作决定（服务端硬编码状态曾导致"传什么都发布"的假可控契约）。
 */
public record ChapterSaveRequest(
        /** 所属书籍 ID */
        @NotNull(message = "书籍不能为空") Long bookId,
        /** 章节序号（书内唯一） */
        @NotNull(message = "章节号不能为空") Integer chapterNo,
        /** 章节标题 */
        @NotBlank(message = "章节标题不能为空") String title,
        /** 章节正文（发表前过敏感词机审） */
        @NotBlank(message = "章节内容不能为空") String content,
        /** 是否 VIP 章节 */
        Boolean isVip) {
}
