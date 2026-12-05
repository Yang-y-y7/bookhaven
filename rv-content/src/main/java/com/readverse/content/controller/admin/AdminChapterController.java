package com.readverse.content.controller.admin;

import com.readverse.common.result.R;
import com.readverse.content.dto.ChapterReviewRequest;
import com.readverse.content.dto.ChapterSaveRequest;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.service.ChapterService;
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

import java.util.List;

/**
 * 章节管理接口：CRUD 与发布。
 */
@RestController
@RequestMapping("/api/admin/chapters")
@RequiredArgsConstructor
public class AdminChapterController {

    private final ChapterService chapterService;

    /** 章节列表：可按书籍与状态过滤（status 如 PENDING_REVIEW，缺省不过滤），含未发布章节（管理端视角）。 */
    @GetMapping
    @PreAuthorize("hasAuthority('content:chapter:list')")
    public R<List<ContentChapter>> list(@RequestParam(required = false) Long bookId,
                                        @RequestParam(required = false) String status) {
        return R.ok(chapterService.adminList(bookId, status));
    }

    /** 章节详情（含正文），直接读库不走读者侧缓存链路。 */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('content:chapter:list')")
    public R<ContentChapter> detail(@PathVariable Long id) {
        return R.ok(chapterService.getEntity(id));
    }

    /** 新建章节：章节号唯一校验 + 布隆注册 + 元数据刷新在 Service。 */
    @PostMapping
    @PreAuthorize("hasAuthority('content:chapter:add')")
    public R<ContentChapter> create(@Valid @RequestBody ChapterSaveRequest request) {
        return R.ok(chapterService.create(request));
    }

    /** 更新章节：更新后 Service 内失效正文与空值两级缓存。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('content:chapter:edit')")
    public R<ContentChapter> update(@PathVariable Long id, @Valid @RequestBody ChapterSaveRequest request) {
        return R.ok(chapterService.update(id, request));
    }

    /** 删除章节：失效缓存 + 刷新书籍元数据。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('content:chapter:delete')")
    public R<Void> delete(@PathVariable Long id) {
        chapterService.delete(id);
        return R.ok();
    }

    /** 发布章节：仅 DRAFT 可发布（PUBLISHED 幂等），必须再过机审；命中转待复核。 */
    @PutMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('content:chapter:publish')")
    public R<Void> publish(@PathVariable Long id) {
        chapterService.publish(id);
        return R.ok();
    }

    /** 复核待审章节：APPROVE 放行 / REJECT 驳回，PENDING_REVIEW→PUBLISHED 只认本端点。 */
    @PutMapping("/{id}/review")
    @PreAuthorize("hasAuthority('content:chapter:review')")
    public R<String> review(@PathVariable Long id, @Valid @RequestBody ChapterReviewRequest request) {
        return R.ok(chapterService.review(id, request));
    }
}
