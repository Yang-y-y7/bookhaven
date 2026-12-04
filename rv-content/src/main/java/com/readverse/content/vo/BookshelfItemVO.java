package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 书架条目：书籍卡片 + 最近阅读章节。
 */
public record BookshelfItemVO(
        BookCardVO book,
        Long lastChapterId,
        Integer lastChapterNo,
        LocalDateTime updateTime) {
}
