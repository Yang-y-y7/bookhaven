package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.dto.CommentRequest;
import com.readverse.content.entity.BookComment;
import com.readverse.content.entity.CommentLike;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.BookCommentMapper;
import com.readverse.content.mapper.CommentLikeMapper;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.vo.CommentAdminVO;
import com.readverse.content.vo.CommentThreadVO;
import com.readverse.content.vo.CommentVO;
import com.readverse.framework.cache.TwoLevelCacheService;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.framework.mq.EventTypes;
import com.readverse.framework.security.SecurityUtils;
import com.readverse.system.entity.SysUser;
import com.readverse.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 书评服务：楼中楼线程分页 / 发布（回复校验）/ 软删（级联）/ 点赞防重 / 管理端治理。
 *
 * <p>读侧：顶层分页 + root_id 归组拉取楼内回复 + 批量用户映射（消 N+1）→ CommentThreads 组树。
 * 写侧：回复目标校验（存在/同书/可见）防孤儿回复；顶层删除级联软删修"父删子留"；
 * 点赞走 comment_like 唯一键防重 + SQL 原子计数（修"登录用户无限刷赞 + 并发丢计数"）。
 * 评论文本写操作后以 BookService.detailKey 失效书籍详情缓存（commentCount 新鲜度）。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CommentService {

    private final BookCommentMapper commentMapper;
    private final ContentBookMapper bookMapper;
    private final SysUserMapper userMapper;
    private final CommentLikeMapper commentLikeMapper;
    private final TwoLevelCacheService cache;
    private final SensitiveWordService sensitiveWordService;
    private final AuditLogService auditLogService;
    private final EventPublisher eventPublisher;

    /** 书评线程分页：顶层分页（parentId=0）+ 楼内回复全量 + 组树；支持可选章节维度过滤。 */
    public PageResult<CommentThreadVO> pageThreads(Long bookId, Long chapterId, long current, long size) {
        Page<BookComment> page = new Page<>(Math.max(1, current), Math.min(50, Math.max(1, size)));
        IPage<BookComment> topResult = commentMapper.selectPage(page, Wrappers.<BookComment>lambdaQuery()
                .eq(BookComment::getBookId, bookId)
                .eq(chapterId != null, BookComment::getChapterId, chapterId)
                .eq(BookComment::getParentId, 0)
                // status=1 过滤被隐藏的评论，deleted=0 过滤软删
                .eq(BookComment::getStatus, 1)
                .eq(BookComment::getDeleted, 0)
                .orderByDesc(BookComment::getCreateTime));
        List<BookComment> tops = topResult.getRecords();
        List<BookComment> replies = List.of();
        if (!tops.isEmpty()) {
            // 楼内回复一次拉全（root_id IN 顶层 ids），量级为 demo 级全量返回
            replies = commentMapper.selectList(Wrappers.<BookComment>lambdaQuery()
                    .eq(BookComment::getBookId, bookId)
                    .in(BookComment::getRootId, tops.stream().map(BookComment::getId).toList())
                    .eq(BookComment::getStatus, 1)
                    .eq(BookComment::getDeleted, 0)
                    .orderByAsc(BookComment::getCreateTime));
        }
        // 批量用户映射：一页评论一次 SQL，消灭逐条查用户的 N+1
        Set<Long> userIds = new HashSet<>();
        for (BookComment comment : tops) {
            userIds.add(comment.getUserId());
        }
        for (BookComment reply : replies) {
            userIds.add(reply.getUserId());
        }
        Map<Long, SysUser> users = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        List<CommentThreadVO> threads = CommentThreads.assemble(tops, replies, users);
        return PageResult.of(threads, topResult.getTotal(), topResult.getCurrent(), topResult.getSize());
    }

    /** 发表评论：机审拦截 → 回复目标校验（存在/同书/可见）+ root_id 归组（支持回复的回复）→ 回复通知。 */
    @Transactional
    public CommentVO create(CommentRequest request) {
        Long userId = SecurityUtils.requireUserId();
        if (request.bookId() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "bookId 不能为空");
        }
        // 机审：命中直接拒绝。文案通用化不透出命中词（防逐词试撞库）；
        // 未入库无实体 id，历史 biz_id 固定 0，可追溯靠 remark 内容摘要 + operator_id（发表者）
        List<String> hits = sensitiveWordService.scan(request.content());
        if (!hits.isEmpty()) {
            // 独立事务留痕：紧接着的 throw 会回滚本方法事务，同事务写入的留痕会被一并回滚
            try {
                auditLogService.recordIndependent(AuditLogService.BIZ_COMMENT, 0L, "REJECTED", userId,
                        "NONE", "REJECTED", excerpt(request.content(), 100));
            } catch (Exception e) {
                // 留痕失败不得改变拒绝语义：用户仍应收到 SENSITIVE_WORD_HIT 而不是 500
                log.warn("Comment rejection audit failed, content length={}", request.content().length(), e);
            }
            throw new BizException(ErrorCode.SENSITIVE_WORD_HIT);
        }
        // 评论目标书籍必须存在，防脏评论
        ContentBook book = bookMapper.selectById(request.bookId());
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        long parentId = request.parentId() == null ? 0L : request.parentId();
        long rootId = 0L;
        BookComment parent = null;
        if (parentId != 0L) {
            parent = commentMapper.selectById(parentId);
            // 回复校验：父评论存在、同书、正常状态、未软删（防孤儿回复挂到不可见评论下）
            if (parent == null || !parent.getBookId().equals(request.bookId())
                    || parent.getStatus() == null || parent.getStatus() != 1
                    || parent.getDeleted() == null || parent.getDeleted() != 0) {
                throw new BizException(ErrorCode.NOT_FOUND, "回复的评论不存在或不可见");
            }
            // root_id 归组：回复顶层为顶层 id，回复楼内回复继承其 root_id
            rootId = parent.getRootId() != null && parent.getRootId() != 0 ? parent.getRootId() : parent.getId();
        }
        BookComment comment = new BookComment();
        comment.setUserId(userId);
        comment.setBookId(request.bookId());
        // chapterId 可空：为空是整书书评，不为空是章节讨论
        comment.setChapterId(request.chapterId());
        comment.setParentId(parentId);
        comment.setRootId(rootId);
        comment.setContent(request.content());
        comment.setLikeCount(0);
        comment.setStatus(1);
        comment.setDeleted(0);
        commentMapper.insert(comment);
        // 新评论影响书详情 commentCount，失效详情缓存
        cache.evict(BookService.detailKey(request.bookId()));
        SysUser user = userMapper.selectById(userId);
        // 回复通知：COMMENT_REPLIED → 父评论作者（自回复不发；操作人与收件人天然不同人）
        if (parent != null && !parent.getUserId().equals(userId)) {
            String replyNickname = user == null || user.getNickname() == null ? "书友" : user.getNickname();
            eventPublisher.publish(DomainEvent.of(EventTypes.COMMENT_REPLIED, request.bookId(),
                    Map.of("receiverId", parent.getUserId(),
                            "bookId", request.bookId(),
                            "bookTitle", book.getTitle() == null ? "" : book.getTitle(),
                            "replyNickname", replyNickname,
                            "excerpt", excerpt(request.content(), 50))));
        }
        return new CommentVO(comment.getId(), userId,
                user == null ? "书友" : user.getNickname(), user == null ? null : user.getAvatar(),
                comment.getContent(), comment.getLikeCount(), comment.getCreateTime(), parentId, null);
    }

    /** 内容摘要：去空白后截断到指定长度，供审核历史 remark 与通知 excerpt 使用。 */
    private static String excerpt(String text, int limit) {
        if (text == null) {
            return "";
        }
        String compact = text.replaceAll("\\s+", " ").trim();
        return compact.length() <= limit ? compact : compact.substring(0, limit) + "…";
    }

    /** 删除评论：软删，仅本人或 ADMIN；顶层删除级联软删楼内回复。评论不存在报 NOT_FOUND。 */
    @Transactional
    public void delete(Long id) {
        Long userId = SecurityUtils.requireUserId();
        BookComment comment = commentMapper.selectById(id);
        if (comment == null) {
            // 修复静默返回：不存在返回 404 语义
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在");
        }
        // 权限判断：评论作者本人或 ADMIN 角色，其他人一律 FORBIDDEN
        boolean admin = SecurityUtils.getLoginUser().getRoles() != null
                && SecurityUtils.getLoginUser().getRoles().contains("ADMIN");
        if (!comment.getUserId().equals(userId) && !admin) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        softDeleteCascade(comment);
        cache.evict(BookService.detailKey(comment.getBookId()));
    }

    /** 点赞：唯一键防重 + 原子自增（修"登录用户无限刷赞 + 读改写并发丢计数"）。 */
    @Transactional
    public void like(Long id) {
        Long userId = SecurityUtils.requireUserId();
        BookComment comment = commentMapper.selectById(id);
        if (comment == null || comment.getStatus() == null || comment.getStatus() != 1
                || comment.getDeleted() == null || comment.getDeleted() != 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在");
        }
        try {
            CommentLike like = new CommentLike();
            like.setUserId(userId);
            like.setCommentId(id);
            commentLikeMapper.insert(like);
        } catch (DuplicateKeyException e) {
            // 同一用户对同一评论重复点赞：唯一键兜底
            throw new BizException(ErrorCode.CONFLICT, "已点赞过该评论");
        }
        // SQL 原子自增，替代读-改-写
        commentMapper.update(null, Wrappers.<BookComment>lambdaUpdate()
                .eq(BookComment::getId, id)
                .setSql("like_count = like_count + 1"));
    }

    /** 取消点赞：删记录 + 原子自减（计数不为负）。 */
    @Transactional
    public void unlike(Long id) {
        Long userId = SecurityUtils.requireUserId();
        int removed = commentLikeMapper.delete(Wrappers.<CommentLike>lambdaQuery()
                .eq(CommentLike::getUserId, userId)
                .eq(CommentLike::getCommentId, id));
        if (removed > 0) {
            commentMapper.update(null, Wrappers.<BookComment>lambdaUpdate()
                    .eq(BookComment::getId, id)
                    .setSql("like_count = GREATEST(like_count - 1, 0)"));
        }
    }

    /**
     * 管理端评论分页：bookId/status/keyword 过滤，附用户昵称与所属书名。
     * 书名批量映射：一页评论只查一次书表（selectBatchIds，无 @TableLogic 故含软删书，治理侧仍需看到书名），避免 N+1。
     */
    public PageResult<CommentAdminVO> adminPage(Long bookId, Integer status, String keyword, long current, long size) {
        Page<BookComment> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        IPage<BookComment> result = commentMapper.selectPage(page, Wrappers.<BookComment>lambdaQuery()
                .eq(bookId != null, BookComment::getBookId, bookId)
                .eq(status != null, BookComment::getStatus, status)
                .like(StringUtils.hasText(keyword), BookComment::getContent, keyword)
                .orderByDesc(BookComment::getCreateTime));
        Set<Long> userIds = result.getRecords().stream().map(BookComment::getUserId).collect(Collectors.toSet());
        Map<Long, SysUser> users = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        // 批量取书名：id → title；toMap 不接受 null value，标题为空的书兜底为空串
        Set<Long> bookIds = result.getRecords().stream().map(BookComment::getBookId).collect(Collectors.toSet());
        Map<Long, String> bookTitles = bookIds.isEmpty() ? Map.of()
                : bookMapper.selectBatchIds(bookIds).stream()
                        .collect(Collectors.toMap(ContentBook::getId, b -> b.getTitle() == null ? "" : b.getTitle()));
        List<CommentAdminVO> records = result.getRecords().stream()
                .map(comment -> new CommentAdminVO(comment.getId(), comment.getUserId(),
                        nickname(comment.getUserId(), users), comment.getBookId(),
                        comment.getContent(), comment.getLikeCount(), comment.getStatus(),
                        comment.getDeleted(), comment.getCreateTime(),
                        bookTitles.getOrDefault(comment.getBookId(), "")))
                .toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 管理端隐藏/恢复：status 0/1 切换，接线门户侧死防字段为真实治理能力。 */
    @Transactional
    public void adminSetHidden(Long id, boolean hide) {
        BookComment comment = commentMapper.selectById(id);
        if (comment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在");
        }
        comment.setStatus(hide ? 0 : 1);
        commentMapper.updateById(comment);
        cache.evict(BookService.detailKey(comment.getBookId()));
    }

    /** 管理端软删：顶层评论级联软删楼内回复。 */
    @Transactional
    public void adminDelete(Long id) {
        BookComment comment = commentMapper.selectById(id);
        if (comment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在");
        }
        softDeleteCascade(comment);
        cache.evict(BookService.detailKey(comment.getBookId()));
    }

    /** 软删：顶层评论级联（root_id=顶层 id 的回复一并删除，修"父删子留"），回复仅删自身。 */
    private void softDeleteCascade(BookComment comment) {
        if (comment.getParentId() == null || comment.getParentId() == 0) {
            commentMapper.update(null, Wrappers.<BookComment>lambdaUpdate()
                    .eq(BookComment::getId, comment.getId())
                    .or()
                    .eq(BookComment::getRootId, comment.getId())
                    .set(BookComment::getDeleted, 1));
        } else {
            comment.setDeleted(1);
            commentMapper.updateById(comment);
        }
    }

    private String nickname(Long userId, Map<Long, SysUser> users) {
        SysUser user = users.get(userId);
        return user == null || user.getNickname() == null ? "书友" : user.getNickname();
    }
}
