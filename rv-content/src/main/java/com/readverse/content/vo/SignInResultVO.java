package com.readverse.content.vo;

/**
 * 签到结果：奖励积分、连续天数、最新余额。
 */
public record SignInResultVO(
        /** 本次是否签到成功 */
        boolean signed,
        /** 本次获得的奖励积分 */
        int reward,
        /** 签到后的连续签到天数 */
        int continuousDays,
        /** 签到后的积分余额 */
        int balance) {
}
