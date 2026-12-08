// 内容域服务包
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

    // 私有构造器：禁止实例化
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
        // ID → 评论映射，供回复查父评论
        Map<Long, BookComment> byId = new HashMap<>();
        // 第一趟：先放顶层评论，按 ID 入图
        for (BookComment comment : tops) {
            byId.put(comment.getId(), comment);
        }
        // 再放全部回复：回复的回复也能被找到
        for (BookComment reply : replies) {
            byId.put(reply.getId(), reply);
        }
        // 线程结果容器
        List<CommentThreadVO> threads = new ArrayList<>();
        // 每个顶层评论组装一条线程
        for (BookComment top : tops) {
            // 从全部回复中筛出归属本顶层的
            List<CommentVO> children = replies.stream()
                    // 按 root_id 归组（回复的回复也归到同一顶层）
                    .filter(reply -> top.getId().equals(reply.getRootId()))
                    // 按创建时间正序（聊天式）
                    .sorted(Comparator.comparing(BookComment::getCreateTime))
                    // 转回复 VO
                    .map(reply -> toReplyVO(reply, byId, users))
                    // 收集为不可变列表
                    .toList();
            // 构造线程：顶层 ID / 作者 ID / 昵称 / 头像 / 内容 / 点赞数 / 时间 / 回复数 / 回复列表
            threads.add(new CommentThreadVO(top.getId(), top.getUserId(),
                    nickname(top.getUserId(), users), avatar(top.getUserId(), users),
                    top.getContent(), top.getLikeCount(), top.getCreateTime(),
                    (long) children.size(), children));
        }
        // 返回线程列表
        return threads;
    }

    /** 回复视图：父评论不是所属顶层时带"回复 @父作者昵称"标记。 */
    private static CommentVO toReplyVO(BookComment reply, Map<Long, BookComment> byId, Map<Long, SysUser> users) {
        // 默认无 @ 标记
        String replyToNickname = null;
        // 查父评论（可能为空）
        BookComment parent = reply.getParentId() == null ? null : byId.get(reply.getParentId());
        // 父评论存在且不是顶层 → 这是"回复的回复"
        if (parent != null && !parent.getId().equals(reply.getRootId())) {
            // 取父作者昵称用于 @ 标记
            replyToNickname = nickname(parent.getUserId(), users);
        }
        // 构造回复 VO：ID / 作者 / 昵称 / 头像 / 内容 / 点赞 / 时间 / 父 ID / 回复对象昵称
        return new CommentVO(reply.getId(), reply.getUserId(),
                nickname(reply.getUserId(), users), avatar(reply.getUserId(), users),
                reply.getContent(), reply.getLikeCount(), reply.getCreateTime(),
                reply.getParentId(), replyToNickname);
    }

    // 取昵称，缺失兜底"书友"
    private static String nickname(Long userId, Map<Long, SysUser> users) {
        // 按 ID 查用户
        SysUser user = users.get(userId);
        // 用户或昵称为空都兜底
        return user == null || user.getNickname() == null ? "书友" : user.getNickname();
    }

    // 取头像，缺失返回 null
    private static String avatar(Long userId, Map<Long, SysUser> users) {
        // 按 ID 查用户
        SysUser user = users.get(userId);
        // 用户不存在返回 null，前端用默认头像
        return user == null ? null : user.getAvatar();
    }
}
