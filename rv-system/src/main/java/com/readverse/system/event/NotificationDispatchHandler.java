// 系统域通知事件处理包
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

    // 消费幂等日志中的消费者标识（唯一键组成部分）
    private static final String CONSUMER_NAME = "NotificationDispatchHandler";

    // 按角色编码查角色
    private final SysRoleMapper roleMapper;
    // 按角色 ID 查用户列表
    private final SysUserRoleMapper userRoleMapper;
    // 写站内通知
    private final NotifyService notifyService;
    // 写消费幂等日志
    private final MsgConsumeLogMapper consumeLogMapper;

    /**
     * 统一入口：过滤通知类事件 → 消费幂等 → 按矩阵分发站内通知。
     * 仅处理作者审核、章节审核、评论回复三类事件；统计类事件由其他监听器消费。
     */
    @Transactional
    public void handle(DomainEvent event) {
        // 空事件防御
        if (event == null) {
            // 直接忽略
            return;
        }
        // 取事件类型
        String type = event.type();
        // 作者审核类事件
        // 章节审核类事件
        // 评论回复事件
        boolean notificationEvent = type.startsWith("AUTHOR_AUDIT")
                || type.startsWith("CHAPTER_AUDIT") || EventTypes.COMMENT_REPLIED.equals(type);
        // 非通知类事件（如统计类）
        if (!notificationEvent) {
            // 本 Handler 不介入
            return;
        }
        try {
            // 构造消费日志
            MsgConsumeLog consumeLog = new MsgConsumeLog();
            // 幂等键之一：事件 ID
            consumeLog.setMsgId(event.eventId());
            // 幂等键之一：消费者名
            consumeLog.setConsumer(CONSUMER_NAME);
            // 记录消费状态
            consumeLog.setStatus("SUCCESS");
            // 插入日志；重复则抛唯一键冲突
            consumeLogMapper.insert(consumeLog);
        } catch (DuplicateKeyException e) {
            // 捕获重复消费：记录跳过原因
            log.info("Duplicate event {} skipped by consume log", event.eventId());
            // 已处理过，直接返回，避免重复通知
            return;
        }
        // 取 payload，空则替换为不可变空 Map 防 NPE
        Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
        // 按事件类型分发到具体处理器
        switch (type) {
            // 章节机审命中 → 通知复核人
            case EventTypes.CHAPTER_AUDIT_FLAGGED -> dispatchChapterFlagged(payload, event.bizId());
            // 作者审核结果 → 通知管理员
            case EventTypes.AUTHOR_AUDIT_PASSED, EventTypes.AUTHOR_AUDIT_REJECTED -> dispatchAuthorAudit(type, payload);
            // 其余（COMMENT_REPLIED）→ 通知被回复者
            default -> dispatchCommentReply(payload);
        }
    }

    /** 章节机审命中：通知 ADMIN+OPERATOR 全员复核（排除操作人）。 */
    private void dispatchChapterFlagged(Map<String, Object> payload, Long bookId) {
        // 取操作人 ID（异步线程无 SecurityContext，只能读 payload）
        Long operatorId = asLong(payload.get("operatorId"));
        // 查管理员+运营全员，排除操作人
        List<Long> receivers = receiversByRoles(List.of("ADMIN", "OPERATOR"), operatorId);
        // 标题，缺省空串
        Object title = payload.getOrDefault("title", "");
        // 命中的敏感词，缺省空串
        Object hitWords = payload.getOrDefault("hitWords", "");
        // 拼接通知正文
        String content = "《" + title + "》章节命中敏感词（" + hitWords + "），请前往章节管理复核。";
        // 逐个接收人
        for (Long receiver : receivers) {
            // 写一条站内通知，bizId=书籍 ID
            notifyService.create(receiver, "CHAPTER_AUDIT", "章节待复核", content, bookId);
        }
        // 记录发送数量与标题
        log.info("Chapter flagged notifications sent to {} reviewers, title={}", receivers.size(), title);
    }

    /** 作者审核结果：通知 ADMIN 全员（排除操作人）。 */
    private void dispatchAuthorAudit(String type, Map<String, Object> payload) {
        // 取操作人 ID
        Long operatorId = asLong(payload.get("operatorId"));
        // 查管理员，排除操作人
        List<Long> receivers = receiversByRoles(List.of("ADMIN"), operatorId);
        // 作者名，缺省空串
        Object name = payload.getOrDefault("name", "");
        // 按事件类型后缀判定通过/驳回
        boolean passed = type.endsWith("PASSED");
        // 拼接通知正文
        String content = "作者「" + name + "」审核" + (passed ? "通过" : "被驳回") + "。";
        // 逐个接收人
        for (Long receiver : receivers) {
            // 写通知，bizId=作者 ID
            notifyService.create(receiver, "AUTHOR_AUDIT", "作者审核结果", content, asLong(payload.get("authorId")));
        }
        // 记录审核结果
        log.info("Author audit notifications sent to {} admins, result={}", receivers.size(), passed ? "PASSED" : "REJECTED");
    }

    /** 评论回复：通知父评论作者（payload.receiverId 指定，自回复由发布方过滤）。 */
    private void dispatchCommentReply(Map<String, Object> payload) {
        // 取被回复者 ID（发布方计算，跨线程无法查 SecurityContext）
        Long receiverId = asLong(payload.get("receiverId"));
        // 无接收人
        if (receiverId == null) {
            // 静默跳过（自回复已在发布方过滤）
            return;
        }
        // 书名，缺省空串
        String bookTitle = String.valueOf(payload.getOrDefault("bookTitle", ""));
        // 回复者昵称，缺省空串
        String replyNickname = String.valueOf(payload.getOrDefault("replyNickname", ""));
        // 回复内容摘要，缺省空串
        String excerpt = String.valueOf(payload.getOrDefault("excerpt", ""));
        // 拼接通知正文
        String content = "《" + bookTitle + "》" + replyNickname + " 回复了你的评论：" + excerpt;
        // 写通知，bizId=书籍 ID
        notifyService.create(receiverId, "COMMENT_REPLY", "评论收到新回复", content, asLong(payload.get("bookId")));
    }

    /** 查角色下全部用户 ID（多角色去重，排除操作人；operatorId 为 null 时不过滤）。 */
    private List<Long> receiversByRoles(List<String> roleCodes, Long excludeOperatorId) {
        // 保序去重集合：多角色交叉时同一用户只收一条
        Set<Long> receivers = new LinkedHashSet<>();
        // 遍历角色编码
        for (String roleCode : roleCodes) {
            // 按编码查角色
            SysRole role = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                    // 条件：角色编码相等
                    .eq(SysRole::getCode, roleCode)
                    // 取一条（编码唯一，防御重复数据）
                    .last("limit 1"));
            // 角色不存在：跳过该角色
            if (role == null) {
                continue;
            }
            // 查该角色下所有用户关联，条件：角色 ID 相等
            List<SysUserRole> relations = userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                    .eq(SysUserRole::getRoleId, role.getId()));
            // 遍历关联记录
            for (SysUserRole relation : relations) {
                // 未指定操作人 或 该用户不是操作人
                if (excludeOperatorId == null || !excludeOperatorId.equals(relation.getUserId())) {
                    // 加入接收集合（自动去重）
                    receivers.add(relation.getUserId());
                }
            }
        }
        // 转为 List 返回
        return new ArrayList<>(receivers);
    }

    /** payload 数值兜底转换（JSON 反序列化后可能是 Integer/Long/String）。 */
    private Long asLong(Object value) {
        // 空值：直接返回 null
        if (value == null) {
            return null;
        }
        // 已是 Long：原样返回
        if (value instanceof Long valueAsLong) {
            return valueAsLong;
        }
        // 其他数值类型（Integer/Double 等）：转 long
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            // 字符串兜底解析
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            // 解析失败：返回 null，由调用方判空
            return null;
        }
    }
}
