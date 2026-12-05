package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 评论视图（楼中楼回复视图 / 发表结果）。
 * replyToNickname：回复楼中楼内其他回复时展示"回复 @某人"，直属顶层回复为 null。
 */
public record CommentVO(Long id, Long userId, String nickname, String avatar, String content,
                        Integer likeCount, LocalDateTime createTime, Long parentId, String replyToNickname) {
}
