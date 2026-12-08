package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 加入书架请求体。
 */
public record BookshelfRequest(
        /** 要加入书架的书籍 ID */
        @NotNull(message = "书籍不能为空") Long bookId) {
}
