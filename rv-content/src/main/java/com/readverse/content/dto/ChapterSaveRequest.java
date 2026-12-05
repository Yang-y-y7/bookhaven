package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 章节新增 / 更新请求体（正文、VIP 标记等）。
 * 注意：不含状态字段——章节状态只能由机审与复核动作决定（服务端硬编码状态曾导致"传什么都发布"的假可控契约）。
 */
public record ChapterSaveRequest(
        @NotNull(message = "书籍不能为空") Long bookId,
        @NotNull(message = "章节号不能为空") Integer chapterNo,
        @NotBlank(message = "章节标题不能为空") String title,
        @NotBlank(message = "章节内容不能为空") String content,
        Boolean isVip) {
}
