package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 敏感词视图对象（词库管理页）。
 */
public record SensitiveWordVO(Long id, String word, Integer enabled, LocalDateTime createTime) {
}
