package com.readverse.content.controller.portal;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.framework.security.SecurityUtils;
import com.readverse.system.service.NotifyService;
import com.readverse.system.vo.NotifyVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 门户站内信接口（当前登录读者）：分页 / 未读数 / 已读 / 全部已读。
 * 路径不在 SecurityConfig 的 GET 白名单内，天然要求登录；
 * 越权防护复用 NotifyService（markRead 校验接收人匹配）。
 */
@RestController
@RequestMapping("/api/portal/notifications")
@RequiredArgsConstructor
public class PortalNotifyController {

    private final NotifyService notifyService;

    /** 当前用户通知分页：时间倒序。 */
    @GetMapping
    public R<PageResult<NotifyVO>> page(@RequestParam(defaultValue = "1") long current,
                                        @RequestParam(defaultValue = "10") long size) {
        return R.ok(notifyService.page(SecurityUtils.requireUserId(), current, size));
    }

    /** 未读数：铃铛徽标数据源。 */
    @GetMapping("/unread-count")
    public R<Long> unreadCount() {
        return R.ok(notifyService.unreadCount(SecurityUtils.requireUserId()));
    }

    /** 标记单条已读（仅本人）。 */
    @PutMapping("/{id}/read")
    public R<Void> markRead(@PathVariable Long id) {
        notifyService.markRead(id, SecurityUtils.requireUserId());
        return R.ok();
    }

    /** 全部已读。 */
    @PutMapping("/read-all")
    public R<Void> markAllRead() {
        notifyService.markAllRead(SecurityUtils.requireUserId());
        return R.ok();
    }
}
