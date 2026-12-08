package com.readverse.content.vo;

/**
 * 内容安全看板视图：今日拦截 / 待复核 / 复核结果 / 词库规模。
 */
public record ContentSecurityStatsVO(
        /** 今日拦截数：FLAGGED / REJECTED / SYNC_REJECTED 动作合计 */
        long todayBlocked,
        /** 当前待复核章节数（PENDING_REVIEW） */
        long pendingReview,
        /** 今日复核放行次数（REVIEW_PASSED） */
        long reviewPassed,
        /** 今日复核驳回次数（REVIEW_REJECTED） */
        long reviewRejected,
        /** 敏感词总数 */
        long wordTotal,
        /** 启用中的敏感词数 */
        long wordEnabled) {
}
