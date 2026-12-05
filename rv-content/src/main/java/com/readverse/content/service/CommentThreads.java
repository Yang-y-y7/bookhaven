package com.readverse.content.service;

import com.readverse.content.entity.BookComment;
import com.readverse.content.vo.CommentThreadVO;
import com.readverse.content.vo.CommentVO;
import com.readverse.system.entity.SysUser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 楼中楼组树纯函数：顶层评论 + root_id 归组回复 + 批量用户映射 → 线程视图。
 *
 * <p>展示约定（微信/网易式两层）：回复的回复扁平归组到同一顶层，
 * 楼内以"回复 @某人"标记区分对话对象；回复按时间正序（聊天式）。
 */
public final class CommentThreads {

    private CommentThreads() {
    }

    /**
     * 组树。
     *
     * @param tops    顶层评论（parentId=0，已过滤软删/隐藏）
     * @param replies 归属这些顶层的全部回复（已过滤软删/隐藏）
     * @param users   评论作者映射（未知用户昵称兜底"书友"）
     */
    public static List<CommentThreadVO> assemble(List<BookComment> tops, List<BookComment> replies,
                                                 Map<Long, SysUser> users) {
        Map<Long, BookComment> byId = new HashMap<>();
        for (BookComment comment : tops) {
            byId.put(comment.getId(), comment);
        }
        for (BookComment reply : replies) {
            byId.put(reply.getId(), reply);
        }
        List<CommentThreadVO> threads = new ArrayList<>();
        for (BookComment top : tops) {
            List<CommentVO> children = replies.stream()
                    .filter(reply -> top.getId().equals(reply.getRootId()))
                    .sorted(Comparator.comparing(BookComment::getCreateTime))
                    .map(reply -> toReplyVO(reply, byId, users))
                    .toList();
            threads.add(new CommentThreadVO(top.getId(), top.getUserId(),
                    nickname(top.getUserId(), users), avatar(top.getUserId(), users),
                    top.getContent(), top.getLikeCount(), top.getCreateTime(),
                    (long) children.size(), children));
        }
        return threads;
    }

    /** 回复视图：父评论不是所属顶层时带"回复 @父作者昵称"标记。 */
    private static CommentVO toReplyVO(BookComment reply, Map<Long, BookComment> byId, Map<Long, SysUser> users) {
        String replyToNickname = null;
        BookComment parent = reply.getParentId() == null ? null : byId.get(reply.getParentId());
        if (parent != null && !parent.getId().equals(reply.getRootId())) {
            replyToNickname = nickname(parent.getUserId(), users);
        }
        return new CommentVO(reply.getId(), reply.getUserId(),
                nickname(reply.getUserId(), users), avatar(reply.getUserId(), users),
                reply.getContent(), reply.getLikeCount(), reply.getCreateTime(),
                reply.getParentId(), replyToNickname);
    }

    private static String nickname(Long userId, Map<Long, SysUser> users) {
        SysUser user = users.get(userId);
        return user == null || user.getNickname() == null ? "书友" : user.getNickname();
    }

    private static String avatar(Long userId, Map<Long, SysUser> users) {
        SysUser user = users.get(userId);
        return user == null ? null : user.getAvatar();
    }
}
