package com.readverse.content.vo;

import java.util.List;

/**
 * 门户首页聚合：分类树 + 新书 + 热书 + 排行。
 */
public record HomeVO(
        /** 分类树 */
        List<CategoryVO> categories,
        /** 新书列表 */
        List<BookCardVO> newBooks,
        /** 热门书籍列表 */
        List<BookCardVO> hotBooks,
        /** 排行榜条目列表 */
        List<RankItemVO> rankings) {
}
