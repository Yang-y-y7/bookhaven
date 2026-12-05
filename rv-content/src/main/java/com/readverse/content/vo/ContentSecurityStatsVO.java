package com.readverse.content.vo;

/**
 * 内容安全看板视图：今日拦截 / 待复核 / 复核结果 / 词库规模。
 */
public record ContentSecurityStatsVO(
        long todayBlocked,
        long pendingReview,
        long reviewPassed,
        long reviewRejected,
        long wordTotal,
        long wordEnabled) {
}
