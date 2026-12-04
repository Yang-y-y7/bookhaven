package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 加入书架请求体。
 */
public record BookshelfRequest(@NotNull(message = "书籍不能为空") Long bookId) {
}
