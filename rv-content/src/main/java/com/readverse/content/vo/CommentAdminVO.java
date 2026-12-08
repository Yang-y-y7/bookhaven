package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 评论治理视图（管理端列表）：附用户昵称、所属书名与隐藏/软删状态；
 * bookTitle 为新增展示字段（查询带出，不改既有字段与契约）。
 */
public record CommentAdminVO(
        /** 评论 ID */
        Long id,
        /** 发表用户 ID */
        Long userId,
        /** 用户昵称（联查带出） */
        String nickname,
        /** 所属书籍 ID */
        Long bookId,
        /** 评论正文 */
        String content,
        /** 点赞数 */
        Integer likeCount,
        /** 状态：1=正常可见，0=已隐藏 */
        Integer status,
        /** 软删标记：0=正常，1=已删除 */
        Integer deleted,
        /** 发表时间 */
        LocalDateTime createTime,
        /** 所属书名（联查带出，供治理列表展示） */
        String bookTitle) {
}
