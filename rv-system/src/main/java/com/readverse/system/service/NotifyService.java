package com.readverse.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.result.PageResult;
import com.readverse.system.entity.SysNotify;
import com.readverse.system.mapper.SysNotifyMapper;
import com.readverse.system.vo.NotifyVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 站内通知服务：通知列表、未读数、已读标记；写入方为各业务事件监听器。 */
@Service
@RequiredArgsConstructor
public class NotifyService {

    private final SysNotifyMapper notifyMapper;

    /** 分页查询指定接收人的通知（按创建时间倒序）。 */
    public PageResult<NotifyVO> page(Long receiverId, long current, long size) {
        Page<SysNotify> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        IPage<SysNotify> result = notifyMapper.selectPage(page, Wrappers.<SysNotify>lambdaQuery()
                .eq(SysNotify::getReceiverId, receiverId)
                .orderByDesc(SysNotify::getCreateTime));
        List<NotifyVO> records = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 统计未读通知数，供前端红点展示。 */
    public long unreadCount(Long receiverId) {
        Long count = notifyMapper.selectCount(Wrappers.<SysNotify>lambdaQuery()
                .eq(SysNotify::getReceiverId, receiverId)
                .eq(SysNotify::getIsRead, false));
        return count == null ? 0 : count;
    }

    /** 标记单条通知已读；接收人不匹配时静默忽略，防止越权改他人通知。 */
    public void markRead(Long id, Long receiverId) {
        SysNotify notify = notifyMapper.selectById(id);
        if (notify == null || !notify.getReceiverId().equals(receiverId)) {
            return;
        }
        notify.setIsRead(true);
        notifyMapper.updateById(notify);
    }

    /** 一键全部已读：仅更新该接收人未读的通知。 */
    public void markAllRead(Long receiverId) {
        SysNotify update = new SysNotify();
        update.setIsRead(true);
        notifyMapper.update(update, Wrappers.<SysNotify>lambdaUpdate()
                .eq(SysNotify::getReceiverId, receiverId)
                .eq(SysNotify::getIsRead, false));
    }

    /** 创建一条通知（事件监听器在收到审核结果事件时调用）。 */
    public void create(Long receiverId, String type, String title, String content, Long bizId) {
        SysNotify notify = new SysNotify();
        notify.setReceiverId(receiverId);
        notify.setType(type);
        notify.setTitle(title);
        notify.setContent(content);
        notify.setBizId(bizId);
        notify.setIsRead(false);
        notifyMapper.insert(notify);
    }

    /** 实体转 VO。 */
    private NotifyVO toVO(SysNotify notify) {
        return new NotifyVO(notify.getId(), notify.getType(), notify.getTitle(), notify.getContent(),
                notify.getBizId(), notify.getIsRead(), notify.getCreateTime());
    }
}
