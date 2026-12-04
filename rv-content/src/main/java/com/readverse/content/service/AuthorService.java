package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.dto.AuthorSaveRequest;
import com.readverse.content.dto.AuditRequest;
import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentBookMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 作者服务：作者 CRUD、审核状态流转、作品数冗余字段维护。
 */
@Service
@RequiredArgsConstructor
public class AuthorService {

    private final ContentAuthorMapper authorMapper;
    private final ContentBookMapper bookMapper;

    /** 管理端作者分页：关键词/状态过滤。 */
    public PageResult<ContentAuthor> page(long current, long size, String keyword, String status) {
        Page<ContentAuthor> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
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
        ContentAuthor author = new ContentAuthor();
        author.setName(request.name());
        author.setAvatar(request.avatar());
        author.setIntro(request.intro());
        // 管理端创建的作者默认免审核；采集模块自动建档同样置 APPROVED
        author.setStatus("APPROVED");
        author.setBookCount(0);
        author.setDeleted(0);
        authorMapper.insert(author);
        return author;
    }

    @Transactional
    public ContentAuthor update(Long id, AuthorSaveRequest request) {
        ContentAuthor author = get(id);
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
        Long books = bookMapper.selectCount(Wrappers.<ContentBook>lambdaQuery().eq(ContentBook::getAuthorId, id));
        if (books != null && books > 0) {
            throw new BizException(ErrorCode.CONFLICT, "该作者下仍有书籍，不能删除");
        }
        authorMapper.deleteById(id);
    }

    /** 审核作者：流转状态并落审核备注。 */
    @Transactional
    public void audit(Long id, AuditRequest request) {
        ContentAuthor author = get(id);
        author.setStatus(request.status());
        author.setAuditRemark(request.remark());
        authorMapper.updateById(author);
    }

    /** 重算作者作品数冗余字段（只统计未删除书籍），书籍增删后调用。 */
    public void refreshBookCount(Long authorId) {
        Long count = bookMapper.selectCount(Wrappers.<ContentBook>lambdaQuery()
                .eq(ContentBook::getAuthorId, authorId)
                // 软删书籍不计入作品数
                .eq(ContentBook::getDeleted, 0));
        ContentAuthor author = authorMapper.selectById(authorId);
        if (author != null) {
            author.setBookCount(count == null ? 0 : count.intValue());
            authorMapper.updateById(author);
        }
    }
}
