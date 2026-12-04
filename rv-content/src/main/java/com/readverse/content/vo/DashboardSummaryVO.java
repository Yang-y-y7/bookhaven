package com.readverse.content.vo;

/**
 * 运营看板汇总数据。
 */
public record DashboardSummaryVO(
        long books,
        long chapters,
        long users,
        long todayReads,
        long pendingTasks,
        double crawlSuccessRate) {
}
