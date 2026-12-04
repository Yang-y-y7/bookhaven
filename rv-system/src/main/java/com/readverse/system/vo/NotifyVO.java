package com.readverse.system.vo;

import java.time.LocalDateTime;

/**
 * 站内通知视图对象。
 */
public record NotifyVO(
        Long id,
        String type,
        String title,
        String content,
        Long bizId,
        Boolean isRead,
        LocalDateTime createTime) {
}
