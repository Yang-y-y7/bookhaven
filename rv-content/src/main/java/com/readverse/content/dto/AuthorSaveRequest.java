package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 作者新增 / 更新请求体。
 */
public record AuthorSaveRequest(
        @NotBlank(message = "作者名不能为空") String name,
        String avatar,
        String intro) {
}
