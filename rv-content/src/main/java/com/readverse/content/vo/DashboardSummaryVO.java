package com.readverse.content.vo;

/**
 * 运营看板汇总数据。
 */
public record DashboardSummaryVO(
        /** 书籍总数 */
        long books,
        /** 章节总数 */
        long chapters,
        /** 用户总数 */
        long users,
        /** 今日阅读记录更新数 */
        long todayReads,
        /** 待处理任务数（当前固定 0，预留位） */
        long pendingTasks,
        /** 采集成功率（当前固定 0，预留位） */
        double crawlSuccessRate) {
}
