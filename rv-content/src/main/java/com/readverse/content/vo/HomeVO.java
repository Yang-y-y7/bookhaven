package com.readverse.content.vo;

import java.util.List;

/**
 * 门户首页聚合：分类树 + 新书 + 热书 + 排行。
 */
public record HomeVO(
        List<CategoryVO> categories,
        List<BookCardVO> newBooks,
        List<BookCardVO> hotBooks,
        List<RankItemVO> rankings) {
}
