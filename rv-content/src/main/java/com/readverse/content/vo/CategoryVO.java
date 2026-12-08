package com.readverse.content.vo;

import java.util.List;

/**
 * 分类树节点（含 children）。
 */
public record CategoryVO(
        /** 分类 ID */
        Long id,
        /** 父分类 ID，0 为顶级 */
        Long parentId,
        /** 分类名称 */
        String name,
        /** 分类编码 */
        String code,
        /** 排序权重 */
        Integer sort,
        /** 分类图标 URL */
        String icon,
        /** 子分类列表，叶子节点为空列表 */
        List<CategoryVO> children) {
}
