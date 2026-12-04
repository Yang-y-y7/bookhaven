package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.dto.CommentRequest;
import com.readverse.content.entity.BookComment;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.BookCommentMapper;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.vo.CommentVO;
import com.readverse.framework.security.SecurityUtils;
import com.readverse.system.entity.SysUser;
import com.readverse.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 书评服务：评论分页 / 发布 / 删除（仅本人或 ADMIN，软删）/ 点赞。
 */
@Service
@RequiredArgsConstructor
public class CommentService {

    private final BookCommentMapper commentMapper;
    private final ContentBookMapper bookMapper;
    private final SysUserMapper userMapper;

    /** 书评分页：只展示正常状态（status=1）且未软删的评论，按时间倒序。 */
    public PageResult<CommentVO> page(Long bookId, long current, long size) {
        Page<BookComment> page = new Page<>(Math.max(1, current), Math.min(50, Math.max(1, size)));
        IPage<BookComment> result = commentMapper.selectPage(page, Wrappers.<BookComment>lambdaQuery()
                .eq(BookComment::getBookId, bookId)
                // status=1 过滤被风控/屏蔽的评论，deleted=0 过滤软删
                .eq(BookComment::getStatus, 1)
                .eq(BookComment::getDeleted, 0)
                .orderByDesc(BookComment::getCreateTime));
        // 实体转 VO 时补齐用户昵称与头像
        List<CommentVO> records = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 发表书评：支持 parentId 楼中楼回复，点赞数/状态初始化。 */
    @Transactional
    public CommentVO create(CommentRequest request) {
        Long userId = SecurityUtils.requireUserId();
        if (request.bookId() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "bookId 不能为空");
        }
        // 评论目标书籍必须存在，防脏评论
        ContentBook book = bookMapper.selectById(request.bookId());
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        BookComment comment = new BookComment();
        comment.setUserId(userId);
        comment.setBookId(request.bookId());
        // chapterId 可空：为空是整书书评，不为空是章节讨论
        comment.setChapterId(request.chapterId());
        // parentId=0 表示顶层评论，非 0 为回复某条评论
        comment.setParentId(request.parentId() == null ? 0L : request.parentId());
        comment.setContent(request.content());
        comment.setLikeCount(0);
        comment.setStatus(1);
        comment.setDeleted(0);
        commentMapper.insert(comment);
        return toVO(comment);
    }

    /** 删除评论：软删，仅本人或 ADMIN 有权操作。 */
    @Transactional
    public void delete(Long id) {
        Long userId = SecurityUtils.requireUserId();
        BookComment comment = commentMapper.selectById(id);
        if (comment == null) {
            return;
        }
        // 权限判断：评论作者本人或 ADMIN 角色，其他人一律 FORBIDDEN
        boolean admin = SecurityUtils.getLoginUser().getRoles() != null
                && SecurityUtils.getLoginUser().getRoles().contains("ADMIN");
        if (!comment.getUserId().equals(userId) && !admin) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        // 软删（deleted=1）保留数据可追溯，列表查询会过滤
        comment.setDeleted(1);
        commentMapper.updateById(comment);
    }

    /** 点赞：计数 +1（弱一致，未做防重）。 */
    @Transactional
    public void like(Long id) {
        BookComment comment = commentMapper.selectById(id);
        if (comment == null) {
            return;
        }
        // 直接读改写 +1：点赞属弱一致场景，极端并发丢一两次计数可接受
        comment.setLikeCount((comment.getLikeCount() == null ? 0 : comment.getLikeCount()) + 1);
        commentMapper.updateById(comment);
    }

    /** 实体转 VO：联查用户表补昵称头像，用户不存在时兜底"书友"。 */
    private CommentVO toVO(BookComment comment) {
        SysUser user = userMapper.selectById(comment.getUserId());
        return new CommentVO(comment.getId(), comment.getUserId(),
                user == null ? "书友" : user.getNickname(),
                user == null ? null : user.getAvatar(),
                comment.getContent(), comment.getLikeCount(), comment.getCreateTime());
    }
}
