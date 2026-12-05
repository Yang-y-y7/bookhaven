package com.readverse.content.controller.admin;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.service.CommentService;
import com.readverse.content.vo.CommentAdminVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论治理接口（管理端）：全量分页 / 隐藏 / 恢复 / 删除。
 * status 字段由此接线为真实治理能力（此前恒写 1 无写入方，门户过滤是死防）。
 */
@RestController
@RequestMapping("/api/admin/comments")
@RequiredArgsConstructor
public class AdminCommentController {

    private final CommentService commentService;

    /** 评论全量分页：bookId/status/keyword 过滤，附用户昵称。 */
    @GetMapping
    @PreAuthorize("hasAuthority('content:comment:list')")
    public R<PageResult<CommentAdminVO>> page(@RequestParam(required = false) Long bookId,
                                              @RequestParam(required = false) Integer status,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(defaultValue = "1") long current,
                                              @RequestParam(defaultValue = "10") long size) {
        return R.ok(commentService.adminPage(bookId, status, keyword, current, size));
    }

    /** 隐藏评论：status=0，门户侧立即不可见。 */
    @PutMapping("/{id}/hide")
    @PreAuthorize("hasAuthority('content:comment:hide')")
    public R<Void> hide(@PathVariable Long id) {
        commentService.adminSetHidden(id, true);
        return R.ok();
    }

    /** 恢复评论：status=1。 */
    @PutMapping("/{id}/restore")
    @PreAuthorize("hasAuthority('content:comment:hide')")
    public R<Void> restore(@PathVariable Long id) {
        commentService.adminSetHidden(id, false);
        return R.ok();
    }

    /** 软删评论：顶层评论级联软删楼内回复。 */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('content:comment:delete')")
    public R<Void> delete(@PathVariable Long id) {
        commentService.adminDelete(id);
        return R.ok();
    }
}
