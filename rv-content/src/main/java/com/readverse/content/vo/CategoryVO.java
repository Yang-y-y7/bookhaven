package com.readverse.content.vo;

import java.util.List;

/**
 * 分类树节点（含 children）。
 */
public record CategoryVO(
        Long id,
        Long parentId,
        String name,
        String code,
        Integer sort,
        String icon,
        List<CategoryVO> children) {
}
