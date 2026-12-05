package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 书籍新增 / 更新请求体（作者、分类、VIP 标记等）。
 * 注意：不含状态字段——状态变更只走 publish/unpublish 端点（曾导致"请求体带状态直接上架"旁路）。
 */
public record BookSaveRequest(
        @NotBlank(message = "书名不能为空") String title,
        String subtitle,
        @NotNull(message = "作者不能为空") Long authorId,
        @NotNull(message = "分类不能为空") Long categoryId,
        String coverUrl,
        String intro,
        Boolean isVip) {
}
