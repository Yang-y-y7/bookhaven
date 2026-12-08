package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 作者新增 / 更新请求体。
 */
public record AuthorSaveRequest(
        /** 作者名称 */
        @NotBlank(message = "作者名不能为空") String name,
        /** 作者头像 URL */
        String avatar,
        /** 作者简介 */
        String intro) {
}
