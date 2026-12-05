package com.readverse.content.constant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 章节状态机守卫测试：publish 端点与复核动作的合法迁移矩阵。
 * 状态机：新增→机审分流（PUBLISHED / PENDING_REVIEW）；
 * DRAFT 仅由复核驳回产生；PENDING_REVIEW→PUBLISHED 只认复核动作。
 */
class ChapterStatusFlowTest {

    @Test
    void publishIsLegalOnlyFromDraft() {
        assertThat(ChapterStatus.canPublish(ChapterStatus.DRAFT)).isTrue();
        assertThat(ChapterStatus.canPublish(ChapterStatus.PUBLISHED)).isTrue();
        assertThat(ChapterStatus.canPublish(ChapterStatus.PENDING_REVIEW)).isFalse();
    }

    @Test
    void reviewIsLegalOnlyFromPendingReview() {
        assertThat(ChapterStatus.canReview(ChapterStatus.PENDING_REVIEW)).isTrue();
        assertThat(ChapterStatus.canReview(ChapterStatus.DRAFT)).isFalse();
        assertThat(ChapterStatus.canReview(ChapterStatus.PUBLISHED)).isFalse();
    }
}
