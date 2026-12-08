package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 敏感词新增请求体。
 */
public record SensitiveWordAddRequest(
        /** 敏感词本体（唯一，重复添加返回冲突） */
        @NotBlank(message = "敏感词不能为空") String word) {
}
