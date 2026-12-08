// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.constant.ChapterStatus;
import com.readverse.content.entity.ContentAuditLog;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.entity.ContentSensitiveWord;
import com.readverse.content.mapper.ContentAuditLogMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ContentSensitiveWordMapper;
import com.readverse.content.vo.ContentSecurityStatsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 内容安全看板服务：拦截/待复核/复核结果/词库规模聚合。
 * 拦截口径：FLAGGED（章节机审）+ REJECTED（评论机审）+ SYNC_REJECTED（采集机审）。
 */
@Service
@RequiredArgsConstructor
public class ContentSecurityService {

    // 查审核历史（拦截/复核动作计数）
    private final ContentAuditLogMapper auditLogMapper;
    // 查章节（待复核计数）
    private final ContentChapterMapper chapterMapper;
    // 查词库（总数/启用数）
    private final ContentSensitiveWordMapper sensitiveWordMapper;

    /** 内容安全看板聚合。 */
    public ContentSecurityStatsVO stats() {
        // 取当天日期作为"今日拦截"过滤基准
        LocalDate today = LocalDate.now();
        // 今日拦截：章节机审/评论机审/采集机审三类合计
        long todayBlocked = countActions(today, List.of("FLAGGED", "REJECTED", "SYNC_REJECTED"));
        // 累计复核通过（人工复核 + 作者审核兼容口径）
        long reviewPassed = countActions(null, List.of("REVIEW_PASSED", "PASS"));
        // 累计复核拒绝
        long reviewRejected = countActions(null, List.of("REVIEW_REJECTED", "REJECT"));
        // 待复核章节数：状态=待复核且排除软删
        Long pendingReview = chapterMapper.selectCount(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getStatus, ChapterStatus.PENDING_REVIEW)
                .eq(ContentChapter::getDeleted, 0));
        // 词库总数（含停用词）
        Long wordTotal = sensitiveWordMapper.selectCount(null);
        // 启用词数：只统计启用状态
        Long wordEnabled = sensitiveWordMapper.selectCount(Wrappers.<ContentSensitiveWord>lambdaQuery()
                .eq(ContentSensitiveWord::getEnabled, 1));
        // count 可能返回 null，统一兜底 0
        return new ContentSecurityStatsVO(todayBlocked, pendingReview == null ? 0 : pendingReview,
                reviewPassed, reviewRejected, wordTotal == null ? 0 : wordTotal, wordEnabled == null ? 0 : wordEnabled);
    }

    /** 审核历史按动作计数（可按日期过滤；since 为 null 查全部）。 */
    private long countActions(LocalDate since, List<String> actions) {
        // 先求值再进 lambda：避免条件参数在构建期就触发 null 解引用
        // 提前算好当天零点，避免 lambda 内空解引用
        LocalDateTime from = since == null ? null : since.atStartOfDay();
        // 查询计数：动作白名单过滤；since=null 时不加日期下界
        Long count = auditLogMapper.selectCount(Wrappers.<ContentAuditLog>lambdaQuery()
                .in(ContentAuditLog::getAction, actions)
                .ge(since != null, ContentAuditLog::getCreateTime, from));
        // null 兜底为 0
        return count == null ? 0 : count;
    }
}
