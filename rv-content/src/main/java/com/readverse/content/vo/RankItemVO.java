package com.readverse.content.vo;

/**
 * 排行榜条目：名次 + 书籍卡片 + 点击量。
 */
public record RankItemVO(
        int rank,
        BookCardVO book,
        double score) {
}
