package com.readverse.content.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 敏感词批量导入请求体：逐行解析由前端完成，后端去重跳过已存在。
 */
public record SensitiveWordBatchRequest(
        /** 待导入敏感词列表，逐行拆分后的词 */
        @NotEmpty(message = "导入列表不能为空") List<String> words) {
}
