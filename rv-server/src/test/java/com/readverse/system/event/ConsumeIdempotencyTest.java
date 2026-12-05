package com.readverse.system.event;

import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventTypes;
import com.readverse.system.entity.MsgConsumeLog;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.MsgConsumeLogMapper;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.service.NotifyService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 消费幂等与通知矩阵测试（mock 依赖，走 NotificationDispatchHandler 公共入口）：
 * 1. 唯一键冲突（重复投递）→ 直接跳过，不产生任何通知；
 * 2. 首次投递 → 按角色通知并排除操作人本人；
 * 3. COMMENT_REPLIED → 按 payload.receiverId 定点通知父评论作者。
 */
class ConsumeIdempotencyTest {

    private DomainEvent authorAuditEvent() {
        return DomainEvent.of(EventTypes.AUTHOR_AUDIT_PASSED, 5L,
                Map.of("authorId", 5L, "name", "测试作者", "operatorId", 99L));
    }

    /** 组装 Handler：ADMIN 角色下有 7、99 两个用户（99 同时是 operatorId）。 */
    private NotificationDispatchHandler handler(MsgConsumeLogMapper consumeLogMapper, NotifyService notifyService) {
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        SysRole admin = new SysRole();
        admin.setId(1L);
        admin.setCode("ADMIN");
        when(roleMapper.selectOne(any())).thenReturn(admin);
        SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
        SysUserRole first = new SysUserRole();
        first.setUserId(7L);
        first.setRoleId(1L);
        SysUserRole operator = new SysUserRole();
        operator.setUserId(99L);
        operator.setRoleId(1L);
        when(userRoleMapper.selectList(any())).thenReturn(List.of(first, operator));
        return new NotificationDispatchHandler(roleMapper, userRoleMapper, notifyService, consumeLogMapper);
    }

    @Test
    void skipsDuplicateEventWithoutCreatingNotifications() {
        MsgConsumeLogMapper consumeLogMapper = mock(MsgConsumeLogMapper.class);
        when(consumeLogMapper.insert(any(MsgConsumeLog.class)))
                .thenThrow(new DuplicateKeyException("duplicate msg_id + consumer"));
        NotifyService notifyService = mock(NotifyService.class);
        NotificationDispatchHandler handler = handler(consumeLogMapper, notifyService);

        handler.handle(authorAuditEvent());

        verify(notifyService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void notifiesAdminUsersExcludingOperatorOnFirstDelivery() {
        MsgConsumeLogMapper consumeLogMapper = mock(MsgConsumeLogMapper.class);
        NotifyService notifyService = mock(NotifyService.class);
        NotificationDispatchHandler handler = handler(consumeLogMapper, notifyService);

        handler.handle(authorAuditEvent());

        ArgumentCaptor<Long> receiver = ArgumentCaptor.forClass(Long.class);
        verify(notifyService, times(1)).create(receiver.capture(), eq("AUTHOR_AUDIT"), anyString(), anyString(), any());
        assertThat(receiver.getValue()).isEqualTo(7L);
        verify(notifyService, never()).create(eq(99L), anyString(), anyString(), anyString(), any());
    }

    @Test
    void routesCommentReplyToParentCommentAuthorFromPayload() {
        MsgConsumeLogMapper consumeLogMapper = mock(MsgConsumeLogMapper.class);
        NotifyService notifyService = mock(NotifyService.class);
        NotificationDispatchHandler handler = handler(consumeLogMapper, notifyService);
        DomainEvent reply = DomainEvent.of(EventTypes.COMMENT_REPLIED, 3L,
                Map.of("bookId", 3L, "bookTitle", "测试书", "replyNickname", "小阅", "excerpt", "说得对", "receiverId", 42L));

        handler.handle(reply);

        verify(notifyService, times(1)).create(eq(42L), eq("COMMENT_REPLY"),
                eq("评论收到新回复"), anyString(), eq(3L));
        verify(notifyService, never()).create(any(), eq("AUTHOR_AUDIT"), anyString(), anyString(), any());
    }

    @Test
    void ignoresNonNotificationEvents() {
        MsgConsumeLogMapper consumeLogMapper = mock(MsgConsumeLogMapper.class);
        NotifyService notifyService = mock(NotifyService.class);
        NotificationDispatchHandler handler = handler(consumeLogMapper, notifyService);

        handler.handle(DomainEvent.of(EventTypes.CHAPTER_READ, 1L, Map.of("bookId", 1L)));

        verify(consumeLogMapper, never()).insert(any(MsgConsumeLog.class));
        verify(notifyService, never()).create(any(), any(), any(), any(), any());
    }
}
