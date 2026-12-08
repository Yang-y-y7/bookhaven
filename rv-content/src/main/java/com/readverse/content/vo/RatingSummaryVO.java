package com.readverse.content.vo;

/**
 * 评分概览：均分 + 人数 + 我的评分。
 */
public record RatingSummaryVO(
        /** 全部用户评分平均分 */
        double average,
        /** 参与评分人数 */
        int count,
        /** 当前用户自己的评分，未评分为 null */
        Integer myScore) {
}
