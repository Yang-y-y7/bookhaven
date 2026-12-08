package com.readverse.content.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 评论线程视图（顶层评论 + 楼内回复，微信式两层结构）。
 * 顶层列表分页；每页顶层的回复全量返回（demo 量级，回复分页记 future work）。
 */
public record CommentThreadVO(
        /** 顶层评论 ID */
        Long id,
        /** 发表用户 ID */
        Long userId,
        /** 用户昵称 */
        String nickname,
        /** 用户头像 URL */
        String avatar,
        /** 顶层评论正文 */
        String content,
        /** 点赞数 */
        Integer likeCount,
        /** 发表时间 */
        LocalDateTime createTime,
        /** 楼内回复总数 */
        Long replyCount,
        /** 楼内回复列表（按时间升序） */
        List<CommentVO> replies) {
}
