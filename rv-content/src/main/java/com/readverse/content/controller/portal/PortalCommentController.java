package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.dto.CommentRequest;
import com.readverse.content.service.CommentService;
import com.readverse.content.vo.CommentVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 书评接口：发布 / 删除 / 点赞。
 */
@RestController
@RequestMapping("/api/portal/comments")
@RequiredArgsConstructor
public class PortalCommentController {

    private final CommentService commentService;

    /** 发表书评：parentId 为空是顶层评论，非空是楼中楼回复。 */
    @PostMapping
    public R<CommentVO> create(@Valid @RequestBody CommentRequest request) {
        return R.ok(commentService.create(request));
    }

    /** 删除书评：软删，仅本人或 ADMIN 有权（权限判断在 Service）。 */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        commentService.delete(id);
        return R.ok();
    }

    /** 点赞：计数 +1，弱一致无防重。 */
    @PostMapping("/{id}/like")
    public R<Void> like(@PathVariable Long id) {
        commentService.like(id);
        return R.ok();
    }
}
