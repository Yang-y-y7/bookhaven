package com.readverse.framework.mq;

import java.util.List;

/**
 * 领域事件类型常量：唯一事实源。
 *
 * <p>RabbitMQ 绑定（RabbitConfig）与发布方一律引用本类常量，
 * {@code EventBindingCoverageTest} 断言每个类型都有对应绑定，
 * 新增事件类型漏绑会在 CI 阶段失败，而非运行时静默丢消息。
 */
public final class EventTypes {

    /** 章节阅读（阅读进度/日统计/排行榜消费） */
    public static final String CHAPTER_READ = "CHAPTER_READ";
    /** 章节机审命中拦截 → 通知复核人 */
    public static final String CHAPTER_AUDIT_FLAGGED = "CHAPTER_AUDIT_FLAGGED";
    /** 作者审核通过 → 通知管理员 */
    public static final String AUTHOR_AUDIT_PASSED = "AUTHOR_AUDIT_PASSED";
    /** 作者审核驳回 → 通知管理员 */
    public static final String AUTHOR_AUDIT_REJECTED = "AUTHOR_AUDIT_REJECTED";
    /** 评论回复 → 通知父评论作者 */
    public static final String COMMENT_REPLIED = "COMMENT_REPLIED";

    private EventTypes() {
    }

    /** 全部事件类型（供绑定覆盖测试遍历）。 */
    public static List<String> all() {
        return List.of(CHAPTER_READ, CHAPTER_AUDIT_FLAGGED,
                AUTHOR_AUDIT_PASSED, AUTHOR_AUDIT_REJECTED, COMMENT_REPLIED);
    }
}
