package com.readverse.content.vo;

/**
 * 评分概览：均分 + 人数 + 我的评分。
 */
public record RatingSummaryVO(
        double average,
        int count,
        Integer myScore) {
}
