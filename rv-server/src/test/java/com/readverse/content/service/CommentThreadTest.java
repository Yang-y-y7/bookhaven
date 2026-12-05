package com.readverse.content.service;

import com.readverse.content.entity.BookComment;
import com.readverse.content.vo.CommentThreadVO;
import com.readverse.content.vo.CommentVO;
import com.readverse.system.entity.SysUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 楼中楼组树纯函数测试：顶层 + root_id 归组回复 + 批量用户映射 → 线程视图。
 * 级联软删与回填幂等走 HTTP seam / 手工验证，不属于纯函数单测范围。
 */
class CommentThreadTest {

    private final LocalDateTime base = LocalDateTime.of(2026, 12, 5, 12, 0);

    private BookComment comment(long id, long userId, long parentId, long rootId, LocalDateTime time) {
        BookComment comment = new BookComment();
        comment.setId(id);
        comment.setUserId(userId);
        comment.setParentId(parentId);
        comment.setRootId(rootId);
        comment.setContent("评论 " + id);
        comment.setLikeCount(0);
        comment.setStatus(1);
        comment.setDeleted(0);
        comment.setCreateTime(time);
        return comment;
    }

    private Map<Long, SysUser> users(long... ids) {
        Map<Long, SysUser> map = new HashMap<>();
        for (long id : ids) {
            SysUser user = new SysUser();
            user.setId(id);
            user.setNickname("用户" + id);
            user.setAvatar("avatar-" + id);
            map.put(id, user);
        }
        return map;
    }

    @Test
    void groupsRepliesUnderRootThreadAndSortsAscending() {
        BookComment top = comment(1, 100, 0, 0, base);
        // 乱序提供回复，验证楼内按时间正序
        BookComment reply2 = comment(3, 101, 1, 1, base.plusMinutes(10));
        BookComment reply1 = comment(2, 102, 1, 1, base.plusMinutes(5));

        List<CommentThreadVO> threads = CommentThreads.assemble(List.of(top), List.of(reply2, reply1), users(100, 101, 102));

        assertThat(threads).hasSize(1);
        CommentThreadVO thread = threads.get(0);
        assertThat(thread.replyCount()).isEqualTo(2);
        assertThat(thread.replies()).extracting(CommentVO::id)
                .containsExactly(2L, 3L);
    }

    @Test
    void marksReplyToReplyWithParentAuthorNickname() {
        BookComment top = comment(1, 100, 0, 0, base);
        BookComment reply1 = comment(2, 101, 1, 1, base.plusMinutes(5));
        // 回复的回复：父是 reply1（非顶层），标记"回复 @用户101"
        BookComment reply2 = comment(3, 102, 2, 1, base.plusMinutes(10));

        List<CommentThreadVO> threads = CommentThreads.assemble(List.of(top), List.of(reply1, reply2), users(100, 101, 102));

        assertThat(threads.get(0).replies().get(0).replyToNickname()).isNull();
        assertThat(threads.get(0).replies().get(1).replyToNickname()).isEqualTo("用户101");
    }

    @Test
    void fallsBackToGuestNicknameForUnknownUser() {
        BookComment top = comment(1, 999, 0, 0, base);

        List<CommentThreadVO> threads = CommentThreads.assemble(List.of(top), List.of(), Map.of());

        assertThat(threads.get(0).nickname()).isEqualTo("书友");
    }

    @Test
    void commentWithoutRepliesHasZeroReplyCount() {
        BookComment top1 = comment(1, 100, 0, 0, base);
        BookComment top2 = comment(9, 101, 0, 0, base.plusMinutes(1));

        List<CommentThreadVO> threads = CommentThreads.assemble(List.of(top1, top2), List.of(), users(100, 101));

        assertThat(threads).hasSize(2);
        assertThat(threads).allSatisfy(t -> assertThat(t.replyCount()).isZero());
    }
}
