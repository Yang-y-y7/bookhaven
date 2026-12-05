package com.readverse.content.controller.admin;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.dto.SensitiveWordAddRequest;
import com.readverse.content.dto.SensitiveWordBatchRequest;
import com.readverse.content.dto.SensitiveWordUpdateRequest;
import com.readverse.content.service.SensitiveWordService;
import com.readverse.content.vo.SensitiveWordVO;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 敏感词库管理接口：分页 / 新增 / 批量导入 / 启停 / 删除。
 * 词库变更即时生效（扫描器整体重建），空词库时机审全通过。
 */
@RestController
@RequestMapping("/api/admin/sensitive-words")
@RequiredArgsConstructor
public class SensitiveWordController {

    private final SensitiveWordService sensitiveWordService;

    /** 词库分页：keyword 模糊过滤。 */
    @GetMapping
    @PreAuthorize("hasAuthority('content:sensitive:list')")
    public R<PageResult<SensitiveWordVO>> page(@RequestParam(defaultValue = "1") long current,
                                               @RequestParam(defaultValue = "10") long size,
                                               @RequestParam(required = false) String keyword) {
        return R.ok(sensitiveWordService.page(current, size, keyword));
    }

    /** 新增单个敏感词：重复返回 409。 */
    @PostMapping
    @PreAuthorize("hasAuthority('content:sensitive:add')")
    public R<Void> add(@Valid @RequestBody SensitiveWordAddRequest request) {
        sensitiveWordService.add(request.word());
        return R.ok();
    }

    /** 批量导入：去重跳过已存在，返回实际新增数量。 */
    @PostMapping("/batch")
    @PreAuthorize("hasAuthority('content:sensitive:add')")
    public R<Integer> addBatch(@Valid @RequestBody SensitiveWordBatchRequest request) {
        return R.ok(sensitiveWordService.addBatch(request.words()));
    }

    /** 启停敏感词。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('content:sensitive:edit')")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody SensitiveWordUpdateRequest request) {
        sensitiveWordService.updateEnabled(id, request.enabled());
        return R.ok();
    }

    /** 删除敏感词。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('content:sensitive:delete')")
    public R<Void> delete(@PathVariable Long id) {
        sensitiveWordService.delete(id);
        return R.ok();
    }
}
