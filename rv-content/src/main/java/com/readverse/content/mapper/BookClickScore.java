package com.readverse.content.mapper;

/**
 * 区间点击聚合的投影：bookId + 该书在统计区间内的点击求和（窗口榜候选分）。
 * 分数用 Double 与 {@code RankService.RankCandidate.score}（double）同形，
 * 免去 Long→double 的二次转换与两种数值形状并存。
 */
public record BookClickScore(Long bookId, Double score) {
}
