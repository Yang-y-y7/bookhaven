package com.readverse.content.controller.admin;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.dto.AuditRequest;
import com.readverse.content.dto.BookSaveRequest;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.service.BookService;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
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
 * 书籍管理接口：CRUD、上下架、审核（审核结果触发站内通知事件）。
 */
@RestController
@RequestMapping("/api/admin/books")
@RequiredArgsConstructor
public class AdminBookController {

    private final BookService bookService;

    /** 书籍分页：关键词/状态/分类可选过滤。 */
    @GetMapping
    @PreAuthorize("hasAuthority('content:book:list')")
    public R<PageResult<BookCardVO>> page(@RequestParam(defaultValue = "1") long current,
                                          @RequestParam(defaultValue = "10") long size,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) Long categoryId) {
        return R.ok(bookService.adminPage(current, size, keyword, status, categoryId));
    }

    /** 管理端书详情：portalOnly=false，未上架书籍管理端也可见。 */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('content:book:list')")
    public R<BookDetailVO> detail(@PathVariable Long id) {
        // 与门户共用缓存链路，但不过滤上架状态
        return R.ok(bookService.detail(id, false));
    }

    /** 新建书籍。 */
    @PostMapping
    @PreAuthorize("hasAuthority('content:book:add')")
    public R<ContentBook> create(@Valid @RequestBody BookSaveRequest request) {
        return R.ok(bookService.create(request));
    }

    /** 更新书籍：作者变更时 Service 内同步刷新新旧作者作品数。 */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('content:book:edit')")
    public R<ContentBook> update(@PathVariable Long id, @Valid @RequestBody BookSaveRequest request) {
        return R.ok(bookService.update(id, request));
    }

    /** 删除书籍：级联删章节 + 刷新作者计数 + 失效缓存。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('content:book:delete')")
    public R<Void> delete(@PathVariable Long id) {
        bookService.delete(id);
        return R.ok();
    }

    /** 上架：记发布时间并失效详情/首页缓存。 */
    @PutMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('content:book:publish')")
    public R<Void> publish(@PathVariable Long id) {
        bookService.publish(id);
        return R.ok();
    }

    /** 下架：门户端立即不可见（缓存已失效）。 */
    @PutMapping("/{id}/unpublish")
    @PreAuthorize("hasAuthority('content:book:publish')")
    public R<Void> unpublish(@PathVariable Long id) {
        bookService.unpublish(id);
        return R.ok();
    }

    /** 审核：结果落库并发布领域事件，rv-system 异步生成站内通知。 */
    @PutMapping("/{id}/audit")
    @PreAuthorize("hasAuthority('content:book:audit')")
    public R<Void> audit(@PathVariable Long id, @Valid @RequestBody AuditRequest request) {
        // 状态值合法性由 Service 内 status 映射决定事件类型
        bookService.audit(id, request.status());
        return R.ok();
    }
}
