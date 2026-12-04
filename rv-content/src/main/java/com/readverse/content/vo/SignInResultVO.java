package com.readverse.content.vo;

/**
 * 签到结果：奖励积分、连续天数、最新余额。
 */
public record SignInResultVO(
        boolean signed,
        int reward,
        int continuousDays,
        int balance) {
}
