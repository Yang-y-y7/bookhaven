package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 评论治理视图（管理端列表）：附用户昵称、所属书名与隐藏/软删状态；
 * bookTitle 为新增展示字段（查询带出，不改既有字段与契约）。
 */
public record CommentAdminVO(Long id, Long userId, String nickname, Long bookId, String content,
                             Integer likeCount, Integer status, Integer deleted, LocalDateTime createTime,
                             String bookTitle) {
}
