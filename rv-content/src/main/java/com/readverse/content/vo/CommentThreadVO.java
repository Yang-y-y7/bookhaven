package com.readverse.content.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 评论线程视图（顶层评论 + 楼内回复，微信式两层结构）。
 * 顶层列表分页；每页顶层的回复全量返回（demo 量级，回复分页记 future work）。
 */
public record CommentThreadVO(Long id, Long userId, String nickname, String avatar, String content,
                              Integer likeCount, LocalDateTime createTime,
                              Long replyCount, List<CommentVO> replies) {
}
