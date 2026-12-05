package com.readverse.content.constant;

/**
 * 章节状态常量（content_chapter.status）。
 * 状态机：新增→机审分流（未命中 PUBLISHED / 命中 PENDING_REVIEW）；
 * PENDING_REVIEW → PUBLISHED 只认复核放行；DRAFT 仅由复核驳回产生。
 */
public final class ChapterStatus {

    /** 草稿（复核驳回后的可编辑态） */
    public static final String DRAFT = "DRAFT";
    /** 已发布 */
    public static final String PUBLISHED = "PUBLISHED";
    /** 机审命中待复核 */
    public static final String PENDING_REVIEW = "PENDING_REVIEW";

    private ChapterStatus() {
    }

    /**
     * 发布端点合法性：仅 DRAFT 可发布（PUBLISHED 为幂等重发布，维持既有管理端行为）；
     * PENDING_REVIEW 必须走复核动作，publish 端点不得放行待复核内容。
     */
    public static boolean canPublish(String from) {
        return DRAFT.equals(from) || PUBLISHED.equals(from);
    }

    /** 复核动作合法性：仅 PENDING_REVIEW 可复核（放行或驳回）。 */
    public static boolean canReview(String from) {
        return PENDING_REVIEW.equals(from);
    }
}
