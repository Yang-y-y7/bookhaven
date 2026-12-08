package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 书架条目：书籍卡片 + 最近阅读章节。
 */
public record BookshelfItemVO(
        /** 书籍卡片信息 */
        BookCardVO book,
        /** 最近阅读章节 ID */
        Long lastChapterId,
        /** 最近阅读章节序号 */
        Integer lastChapterNo,
        /** 最近一次阅读/更新时间 */
        LocalDateTime updateTime) {
}
