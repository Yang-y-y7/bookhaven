package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发布书评请求体。
 */
public record CommentRequest(
        /** 书籍 ID */
        Long bookId,
        /** 章节 ID，null 表示针对整本书评论 */
        Long chapterId,
        /** 父评论 ID，0 或不传为顶层评论；回复的回复会继承同一 rootId */
        Long parentId,
        /** 评论正文，最长 1000 字（发表前过敏感词机审） */
        @NotBlank(message = "评论内容不能为空") @Size(max = 1000, message = "评论最多 1000 字") String content) {
}
