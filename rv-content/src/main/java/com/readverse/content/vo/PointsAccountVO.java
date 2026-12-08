package com.readverse.content.vo;

/**
 * 积分账户概览：余额 / 累计获得 / 累计消费。
 */
public record PointsAccountVO(
        /** 当前可用积分余额 */
        Integer balance,
        /** 累计获得积分 */
        Integer totalEarned,
        /** 累计消费积分 */
        Integer totalSpent) {
}
