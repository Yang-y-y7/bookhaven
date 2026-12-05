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

    private final ContentAuditLogMapper auditLogMapper;
    private final ContentChapterMapper chapterMapper;
    private final ContentSensitiveWordMapper sensitiveWordMapper;

    /** 内容安全看板聚合。 */
    public ContentSecurityStatsVO stats() {
        LocalDate today = LocalDate.now();
        long todayBlocked = countActions(today, List.of("FLAGGED", "REJECTED", "SYNC_REJECTED"));
        long reviewPassed = countActions(null, List.of("REVIEW_PASSED", "PASS"));
        long reviewRejected = countActions(null, List.of("REVIEW_REJECTED", "REJECT"));
        Long pendingReview = chapterMapper.selectCount(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getStatus, ChapterStatus.PENDING_REVIEW)
                .eq(ContentChapter::getDeleted, 0));
        Long wordTotal = sensitiveWordMapper.selectCount(null);
        Long wordEnabled = sensitiveWordMapper.selectCount(Wrappers.<ContentSensitiveWord>lambdaQuery()
                .eq(ContentSensitiveWord::getEnabled, 1));
        return new ContentSecurityStatsVO(todayBlocked, pendingReview == null ? 0 : pendingReview,
                reviewPassed, reviewRejected, wordTotal == null ? 0 : wordTotal, wordEnabled == null ? 0 : wordEnabled);
    }

    /** 审核历史按动作计数（可按日期过滤；since 为 null 查全部）。 */
    private long countActions(LocalDate since, List<String> actions) {
        // 先求值再进 lambda：避免条件参数在构建期就触发 null 解引用
        LocalDateTime from = since == null ? null : since.atStartOfDay();
        Long count = auditLogMapper.selectCount(Wrappers.<ContentAuditLog>lambdaQuery()
                .in(ContentAuditLog::getAction, actions)
                .ge(since != null, ContentAuditLog::getCreateTime, from));
        return count == null ? 0 : count;
    }
}
