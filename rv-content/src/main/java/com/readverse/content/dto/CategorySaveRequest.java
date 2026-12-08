package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 分类新增 / 更新请求体。
 */
public record CategorySaveRequest(
        /** 父分类 ID，0 表示顶级分类 */
        Long parentId,
        /** 分类名称 */
        @NotBlank(message = "分类名称不能为空") String name,
        /** 分类编码（唯一） */
        @NotBlank(message = "分类编码不能为空") String code,
        /** 排序权重，升序展示 */
        Integer sort,
        /** 分类图标 URL */
        String icon,
        /** 状态：1=启用，0=停用 */
        Integer status) {
}
