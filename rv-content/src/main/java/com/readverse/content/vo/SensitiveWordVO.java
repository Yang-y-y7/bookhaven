package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 敏感词视图对象（词库管理页）。
 */
public record SensitiveWordVO(
        /** 敏感词 ID */
        Long id,
        /** 敏感词本体 */
        String word,
        /** 启停状态：1=启用，0=停用 */
        Integer enabled,
        /** 创建时间 */
        LocalDateTime createTime) {
}
