package com.readverse.system.event;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.service.NotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 书籍审核结果通知处理器：审核事件链路中与传输方式无关的业务部分。
 *
 * <p>收到 BOOK_AUDIT_* 事件后，查出所有 ADMIN 角色用户并逐一写入站内通知。
 * 本地事件总线与 RabbitMQ 两种模式下共用此 Handler，保证业务逻辑只有一份。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookAuditNotificationHandler {

    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final NotifyService notifyService;

    /** 处理审核事件：非 BOOK_AUDIT 类型直接跳过，通过/驳回生成不同文案。 */
    public void handle(DomainEvent event) {
        // 只处理书籍审核类事件，其他类型事件交由各自 Handler
        if (event == null || !event.type().startsWith("BOOK_AUDIT")) {
            return;
        }
        SysRole admin = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, "ADMIN"));
        if (admin == null) {
            return;
        }
        // 通知接收人 = 拥有 ADMIN 角色的全部用户
        List<Long> receivers = userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                        .eq(SysUserRole::getRoleId, admin.getId()))
                .stream().map(SysUserRole::getUserId).toList();
        Object title = event.payload() == null ? null : event.payload().get("title");
        // 事件类型后缀区分审核结果：*_PASSED → 通过，否则视为驳回
        String result = event.type().endsWith("PASSED") ? "通过" : "驳回";
        String content = "《" + (title == null ? event.bizId() : title) + "》审核" + result + "，点击查看详情。";
        for (Long receiver : receivers) {
            notifyService.create(receiver, "BOOK_AUDIT", "书籍审核结果", content, event.bizId());
        }
        log.info("Book audit notification created for {} admins, event={}", receivers.size(), event.eventId());
    }
}
