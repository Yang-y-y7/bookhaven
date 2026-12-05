package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.dto.CommentRequest;
import com.readverse.framework.ratelimit.RateLimit;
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
 * 书评接口：发布 / 删除 / 点赞（防重）/ 取消点赞。
 * 登录兜底由 SecurityConfig anyRequest().authenticated 承担；
 * Service 内 requireUserId/requireLogin 与限流注解防护刷量。
 */
@RestController
@RequestMapping("/api/portal/comments")
@RequiredArgsConstructor
public class PortalCommentController {

    private final CommentService commentService;

    /** 发表书评：parentId 为空是顶层评论，非空是楼中楼回复（回复目标校验在 Service）。 */
    @PostMapping
    @RateLimit(key = "'comment:create'", dimension = "USER", permits = 5, windowSeconds = 10)
    public R<CommentVO> create(@Valid @RequestBody CommentRequest request) {
        return R.ok(commentService.create(request));
    }

    /** 删除书评：软删，仅本人或 ADMIN 有权（权限判断在 Service），顶层级联软删楼内回复。 */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        commentService.delete(id);
        return R.ok();
    }

    /** 点赞：comment_like 唯一键防重（重复点赞返回 409）+ 原子自增计数。 */
    @PostMapping("/{id}/like")
    @RateLimit(key = "'comment:like'", dimension = "USER", permits = 30, windowSeconds = 10)
    public R<Void> like(@PathVariable Long id) {
        commentService.like(id);
        return R.ok();
    }

    /** 取消点赞：删点赞记录 + 计数原子自减（不为负）。 */
    @DeleteMapping("/{id}/like")
    @RateLimit(key = "'comment:like'", dimension = "USER", permits = 30, windowSeconds = 10)
    public R<Void> unlike(@PathVariable Long id) {
        commentService.unlike(id);
        return R.ok();
    }
}
