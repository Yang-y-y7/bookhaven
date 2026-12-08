// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.constant.AuthorStatus;
import com.readverse.content.dto.AuthorSaveRequest;
import com.readverse.content.dto.AuditRequest;
import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.framework.mq.EventTypes;
import com.readverse.framework.security.LoginUser;
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * 作者服务：作者 CRUD、审核状态流转、作品数冗余字段维护、审核通知与历史。
 */
@Service
@RequiredArgsConstructor
public class AuthorService {

    // 作者表读写
    private final ContentAuthorMapper authorMapper;
    // 书籍表（校验删除引用、重算作品数）
    private final ContentBookMapper bookMapper;
    // 审核留痕服务
    private final AuditLogService auditLogService;
    // 事件发布器（审核结果通知）
    private final EventPublisher eventPublisher;

    /** 管理端作者分页：关键词/状态过滤。 */
    public PageResult<ContentAuthor> page(long current, long size, String keyword, String status) {
        // 页码至少 1、每页最多 100
        Page<ContentAuthor> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 分页查询：按创建时间倒序
        IPage<ContentAuthor> result = authorMapper.selectPage(page, Wrappers.<ContentAuthor>lambdaQuery()
                // 两个过滤条件均为可选：hasText 为 false 时该条件不拼接
                .like(StringUtils.hasText(keyword), ContentAuthor::getName, keyword)
                .eq(StringUtils.hasText(status), ContentAuthor::getStatus, status)
                .orderByDesc(ContentAuthor::getCreateTime));
        return PageResult.of(result);
    }

    /** 全量作者列表（下拉框选作者用），按名称排序。 */
    public List<ContentAuthor> list() {
        return authorMapper.selectList(Wrappers.<ContentAuthor>lambdaQuery()
                .orderByAsc(ContentAuthor::getName));
    }

    /** 取作者实体，不存在抛 NOT_FOUND。 */
    public ContentAuthor get(Long id) {
        ContentAuthor author = authorMapper.selectById(id);
        if (author == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "作者不存在");
        }
        return author;
    }

    /** 新建作者：管理端手动创建直接置审核通过，作品数清零。 */
    @Transactional
    public ContentAuthor create(AuthorSaveRequest request) {
        // 构造作者实体并填资料字段
        ContentAuthor author = new ContentAuthor();
        author.setName(request.name());
        author.setAvatar(request.avatar());
        author.setIntro(request.intro());
        // 管理端创建的作者默认免审核；采集模块自动建档同样置 APPROVED
        author.setStatus(AuthorStatus.APPROVED);
        author.setBookCount(0);
        author.setDeleted(0);
        // 入库
        authorMapper.insert(author);
        return author;
    }

    /** 更新作者资料：只覆盖资料字段，status/bookCount 等系统维护字段不受请求影响。 */
    @Transactional
    public ContentAuthor update(Long id, AuthorSaveRequest request) {
        // 查作者，不存在抛 404
        ContentAuthor author = get(id);
        // 只覆盖资料字段
        author.setName(request.name());
        author.setAvatar(request.avatar());
        author.setIntro(request.intro());
        // 只更新资料字段，不动 status/bookCount 等系统维护字段
        authorMapper.updateById(author);
        return author;
    }

    /** 删除作者：仍有书籍时拒绝删除，防止书籍 authorId 悬空。 */
    @Transactional
    public void delete(Long id) {
        // 统计该作者名下书籍数
        Long books = bookMapper.selectCount(Wrappers.<ContentBook>lambdaQuery().eq(ContentBook::getAuthorId, id));
        if (books != null && books > 0) {
            throw new BizException(ErrorCode.CONFLICT, "该作者下仍有书籍，不能删除");
        }
        // 无书籍引用：删除
        authorMapper.deleteById(id);
    }

    /** 审核作者：状态白名单校验 → 落库 → 历史留痕（PASS/REJECT）→ 发审核结果事件通知 ADMIN（排除操作人）。 */
    @Transactional
    public void audit(Long id, AuditRequest request) {
        // 查作者，不存在抛 404
        ContentAuthor author = get(id);
        // 状态白名单校验：防任意字符串落库（旧行为无校验）
        String status = request.status();
        if (!AuthorStatus.APPROVED.equals(status) && !AuthorStatus.REJECTED.equals(status)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审核状态不合法");
        }
        // 记录变更前状态
        String fromStatus = author.getStatus();
        // 落库新状态与审核备注
        author.setStatus(status);
        author.setAuditRemark(request.remark());
        authorMapper.updateById(author);
        // 取操作人 ID（可能为 null，如系统触发）
        Long operatorId = SecurityUtils.getUserIdOrNull();
        // 异步监听器拿不到 SecurityContext，操作人昵称必须随事件 payload 传递
        String operatorNickname = "";
        LoginUser loginUser = SecurityUtils.getLoginUserOrNull();
        if (loginUser != null) {
            operatorNickname = loginUser.getNickname();
        }
        // 判定通过/驳回
        boolean passed = AuthorStatus.APPROVED.equals(status);
        // 历史留痕：作者审核保留单级信任通道，动作记 PASS / REJECT
        auditLogService.record(AuditLogService.BIZ_AUTHOR, id,
                passed ? "PASS" : "REJECT", operatorId, fromStatus, status, request.remark());
        // 审核结果事件 → ADMIN 全员通知（排除操作人）：payload 携带操作人信息
        eventPublisher.publish(DomainEvent.of(
                passed ? EventTypes.AUTHOR_AUDIT_PASSED : EventTypes.AUTHOR_AUDIT_REJECTED,
                id,
                Map.of("authorId", id,
                        "name", author.getName() == null ? "" : author.getName(),
                        "status", status,
                        "operatorId", operatorId == null ? 0L : operatorId,
                        "operatorNickname", operatorNickname == null ? "" : operatorNickname)));
    }

    /** 重算作者作品数冗余字段（只统计未删除书籍），书籍增删后调用。 */
    public void refreshBookCount(Long authorId) {
        // 统计未删除书籍数：软删书籍不计入作品数
        Long count = bookMapper.selectCount(Wrappers.<ContentBook>lambdaQuery()
                .eq(ContentBook::getAuthorId, authorId)
                .eq(ContentBook::getDeleted, 0));
        // 查作者并更新冗余字段
        ContentAuthor author = authorMapper.selectById(authorId);
        if (author != null) {
            author.setBookCount(count == null ? 0 : count.intValue());
            authorMapper.updateById(author);
        }
    }
}
