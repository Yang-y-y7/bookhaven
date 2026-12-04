package com.readverse.content.vo;

import java.util.List;

/**
 * 当月签到日历：已签日期、连续天数、今日状态。
 */
public record SignInMonthVO(
        String month,
        List<Integer> signedDays,
        int continuousDays,
        boolean signedToday) {
}
