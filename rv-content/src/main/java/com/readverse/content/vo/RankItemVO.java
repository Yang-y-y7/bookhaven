package com.readverse.content.vo;

/**
 * 排行榜条目：名次 + 书籍卡片 + 点击量。
 */
public record RankItemVO(
        /** 榜单名次（从 1 开始） */
        int rank,
        /** 书籍卡片信息 */
        BookCardVO book,
        /** 榜单分值（点击量等派生指标） */
        double score) {
}
