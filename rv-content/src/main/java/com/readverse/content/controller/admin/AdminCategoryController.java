package com.readverse.content.controller.admin;

import com.readverse.common.result.R;
import com.readverse.content.dto.CategorySaveRequest;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.service.CategoryService;
import com.readverse.content.vo.CategoryVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 分类管理接口：分页 / 全量 / CRUD。
 */
@RestController
@RequestMapping("/api/admin/categories")
@RequiredArgsConstructor
public class AdminCategoryController {

    private final CategoryService categoryService;

    /** 分类树：仅启用分类，两趟内存建树，悬空父节点兜底为根。 */
    @GetMapping
    @PreAuthorize("hasAuthority('content:category:list')")
    public R<List<CategoryVO>> tree() {
        return R.ok(categoryService.tree());
    }

    /** 全量分类平铺列表（含停用）：编辑下拉与拖拽排序用。 */
    @GetMapping("/all")
    @PreAuthorize("hasAuthority('content:category:list')")
    public R<List<ContentCategory>> all() {
        return R.ok(categoryService.listAll());
    }

    /** 新建分类：code 唯一校验在 Service。 */
    @PostMapping
    @PreAuthorize("hasAuthority('content:category:add')")
    public R<ContentCategory> create(@Valid @RequestBody CategorySaveRequest request) {
        return R.ok(categoryService.create(request));
    }

    /** 更新分类：禁止把自己设为自己的父分类（防建树自环）。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('content:category:edit')")
    public R<ContentCategory> update(@PathVariable Long id, @Valid @RequestBody CategorySaveRequest request) {
        return R.ok(categoryService.update(id, request));
    }

    /** 删除分类：有子分类或有书籍引用时拒绝（Service 校验）。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('content:category:delete')")
    public R<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return R.ok();
    }
}
