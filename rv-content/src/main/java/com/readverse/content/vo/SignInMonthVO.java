package com.readverse.content.vo;

import java.util.List;

/**
 * 当月签到日历：已签日期、连续天数、今日状态。
 */
public record SignInMonthVO(
        /** 月份，格式 yyyy-MM */
        String month,
        /** 本月已签到日号列表 */
        List<Integer> signedDays,
        /** 当前连续签到天数 */
        int continuousDays,
        /** 今日是否已签到 */
        boolean signedToday) {
}
