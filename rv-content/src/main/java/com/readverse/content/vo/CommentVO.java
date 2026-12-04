package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 书评视图：含评论人昵称头像。
 */
public record CommentVO(
        Long id,
        Long userId,
        String nickname,
        String avatar,
        String content,
        Integer likeCount,
        LocalDateTime createTime) {
}
