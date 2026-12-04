package com.readverse.content.vo;

/**
 * 积分账户概览：余额 / 累计获得 / 累计消费。
 */
public record PointsAccountVO(
        Integer balance,
        Integer totalEarned,
        Integer totalSpent) {
}
