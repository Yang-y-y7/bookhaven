package com.readverse.system.event;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventTypes;
import com.readverse.system.entity.MsgConsumeLog;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.MsgConsumeLogMapper;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.service.NotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 通知分发 Handler：审核类与回复类事件 → 站内通知（与传输方式无关的业务部分）。
 *
 * <p>消费幂等：msg_consume_log 唯一键（eventId + consumer），插入冲突 = 重复消费跳过。
 * **幂等 INSERT 与逐条通知写入必须同一事务**（本方法 @Transactional）——
 * 若日志先提交、通知后失败，消息重投会判"重复"跳过，通知永久丢失（fail-closed 事故）。
 *
 * <p>操作人一律从事件 payload 读取（operatorId/operatorNickname）：
 * 异步/监听线程拿不到 SecurityContext（ThreadLocal 不跨线程），禁止调 SecurityUtils。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatchHandler {

    private static final String CONSUMER_NAME = "NotificationDispatchHandler";

    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final NotifyService notifyService;
    private final MsgConsumeLogMapper consumeLogMapper;

    /**
     * 统一入口：过滤通知类事件 → 消费幂等 → 按矩阵分发站内通知。
     * BOOK_AUDIT_* 为书籍审核兼容分支（审核取消后随 T6 删除）。
     */
    @Transactional
    public void handle(DomainEvent event) {
        if (event == null) {
            return;
        }
        String type = event.type();
        boolean notificationEvent = type.startsWith("AUTHOR_AUDIT")
                || type.startsWith("CHAPTER_AUDIT") || EventTypes.COMMENT_REPLIED.equals(type);
        if (!notificationEvent) {
            return;
        }
        try {
            MsgConsumeLog consumeLog = new MsgConsumeLog();
            consumeLog.setMsgId(event.eventId());
            consumeLog.setConsumer(CONSUMER_NAME);
            consumeLog.setStatus("SUCCESS");
            consumeLogMapper.insert(consumeLog);
        } catch (DuplicateKeyException e) {
            log.info("Duplicate event {} skipped by consume log", event.eventId());
            return;
        }
        Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
        switch (type) {
            case EventTypes.CHAPTER_AUDIT_FLAGGED -> dispatchChapterFlagged(payload, event.bizId());
            case EventTypes.AUTHOR_AUDIT_PASSED, EventTypes.AUTHOR_AUDIT_REJECTED -> dispatchAuthorAudit(type, payload);
            default -> dispatchCommentReply(payload);
        }
    }

    /** 章节机审命中：通知 ADMIN+OPERATOR 全员复核（排除操作人）。 */
    private void dispatchChapterFlagged(Map<String, Object> payload, Long bookId) {
        Long operatorId = asLong(payload.get("operatorId"));
        List<Long> receivers = receiversByRoles(List.of("ADMIN", "OPERATOR"), operatorId);
        Object title = payload.getOrDefault("title", "");
        Object hitWords = payload.getOrDefault("hitWords", "");
        String content = "《" + title + "》章节命中敏感词（" + hitWords + "），请前往章节管理复核。";
        for (Long receiver : receivers) {
            notifyService.create(receiver, "CHAPTER_AUDIT", "章节待复核", content, bookId);
        }
        log.info("Chapter flagged notifications sent to {} reviewers, title={}", receivers.size(), title);
    }

    /** 作者审核结果：通知 ADMIN 全员（排除操作人）。 */
    private void dispatchAuthorAudit(String type, Map<String, Object> payload) {
        Long operatorId = asLong(payload.get("operatorId"));
        List<Long> receivers = receiversByRoles(List.of("ADMIN"), operatorId);
        Object name = payload.getOrDefault("name", "");
        boolean passed = type.endsWith("PASSED");
        String content = "作者「" + name + "」审核" + (passed ? "通过" : "被驳回") + "。";
        for (Long receiver : receivers) {
            notifyService.create(receiver, "AUTHOR_AUDIT", "作者审核结果", content, asLong(payload.get("authorId")));
        }
        log.info("Author audit notifications sent to {} admins, result={}", receivers.size(), passed ? "PASSED" : "REJECTED");
    }

    /** 评论回复：通知父评论作者（payload.receiverId 指定，自回复由发布方过滤）。 */
    private void dispatchCommentReply(Map<String, Object> payload) {
        Long receiverId = asLong(payload.get("receiverId"));
        if (receiverId == null) {
            return;
        }
        String bookTitle = String.valueOf(payload.getOrDefault("bookTitle", ""));
        String replyNickname = String.valueOf(payload.getOrDefault("replyNickname", ""));
        String excerpt = String.valueOf(payload.getOrDefault("excerpt", ""));
        String content = "《" + bookTitle + "》" + replyNickname + " 回复了你的评论：" + excerpt;
        notifyService.create(receiverId, "COMMENT_REPLY", "评论收到新回复", content, asLong(payload.get("bookId")));
    }

    /** 查角色下全部用户 ID（多角色去重，排除操作人；operatorId 为 null 时不过滤）。 */
    private List<Long> receiversByRoles(List<String> roleCodes, Long excludeOperatorId) {
        Set<Long> receivers = new LinkedHashSet<>();
        for (String roleCode : roleCodes) {
            SysRole role = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                    .eq(SysRole::getCode, roleCode)
                    .last("limit 1"));
            if (role == null) {
                continue;
            }
            List<SysUserRole> relations = userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                    .eq(SysUserRole::getRoleId, role.getId()));
            for (SysUserRole relation : relations) {
                if (excludeOperatorId == null || !excludeOperatorId.equals(relation.getUserId())) {
                    receivers.add(relation.getUserId());
                }
            }
        }
        return new ArrayList<>(receivers);
    }

    /** payload 数值兜底转换（JSON 反序列化后可能是 Integer/Long/String）。 */
    private Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Long valueAsLong) {
            return valueAsLong;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
