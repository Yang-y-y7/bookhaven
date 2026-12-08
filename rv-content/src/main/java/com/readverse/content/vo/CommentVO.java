package com.readverse.content.vo;

import java.time.LocalDateTime;

/**
 * 评论视图（楼中楼回复视图 / 发表结果）。
 * replyToNickname：回复楼中楼内其他回复时展示"回复 @某人"，直属顶层回复为 null。
 */
public record CommentVO(
        /** 评论 ID */
        Long id,
        /** 发表用户 ID */
        Long userId,
        /** 用户昵称 */
        String nickname,
        /** 用户头像 URL */
        String avatar,
        /** 评论正文 */
        String content,
        /** 点赞数 */
        Integer likeCount,
        /** 发表时间 */
        LocalDateTime createTime,
        /** 父评论 ID（0 为顶层评论） */
        Long parentId,
        /** 被回复人昵称，仅回复的回复时展示 */
        String replyToNickname) {
}
