package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.dto.BookSaveRequest;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentCategoryMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
import com.readverse.content.vo.CategoryVO;
import com.readverse.content.vo.ChapterSummaryVO;
import com.readverse.content.vo.HomeVO;
import com.readverse.content.vo.RankItemVO;
import com.readverse.framework.cache.TwoLevelCacheService;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 书籍服务：门户查询（带缓存）、管理端 CRUD、上下架、审核事件发布、元数据刷新。
 *
 * <p>缓存策略：书详情 / 目录 / 首页聚合各占一个缓存 key，
 * 任何写操作后统一走 {@link #evict(Long)} 精准失效，避免脏读。
 * 访问量自增与排行榜点击记录失败静默，不影响阅读主流程。
 */
@Service
@RequiredArgsConstructor
public class BookService {

    private final ContentBookMapper bookMapper;
    private final ContentChapterMapper chapterMapper;
    private final ContentCategoryMapper categoryMapper;
    private final AuthorService authorService;
    private final CategoryService categoryService;
    private final BookAssembler assembler;
    private final RankService rankService;
    private final TwoLevelCacheService cache;
    private final EventPublisher eventPublisher;

    /** 管理端书籍分页：关键词/状态/分类过滤。 */
    public PageResult<BookCardVO> adminPage(long current, long size, String keyword, String status, Long categoryId) {
        // 构造分页对象，页码最小 1、每页上限 100（限制管理端一次拉取量）
        Page<ContentBook> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 组合过滤：标题模糊、状态精确、分类精确，默认按更新时间倒序
        IPage<ContentBook> result = bookMapper.selectPage(page, Wrappers.<ContentBook>lambdaQuery()
                .like(StringUtils.hasText(keyword), ContentBook::getTitle, keyword)
                .eq(StringUtils.hasText(status), ContentBook::getStatus, status)
                .eq(categoryId != null, ContentBook::getCategoryId, categoryId)
                .orderByDesc(ContentBook::getUpdateTime));
        // 实体 → 卡片 VO，只给前端展示所需字段
        List<BookCardVO> records = result.getRecords().stream().map(assembler::toCard).toList();
        // 包装为统一分页结果（records + total + current + size）
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 门户书库分页：仅上架书籍，支持 update/new/hot/score 四种排序。 */
    public PageResult<BookCardVO> portalPage(long current, long size, Long categoryId, String keyword, String sort) {
        // 门户每页上限 50，比管理端更小以控制响应体积
        Page<ContentBook> page = new Page<>(Math.max(1, current), Math.min(50, Math.max(1, size)));
        // 基础条件：只查上架书籍（门户不展示草稿/下架）
        var query = Wrappers.<ContentBook>lambdaQuery()
                .eq(ContentBook::getStatus, "ON_SHELF")
                .eq(categoryId != null, ContentBook::getCategoryId, categoryId)
                // 关键词同时命中书名或简介
                .and(StringUtils.hasText(keyword), q -> q
                        .like(ContentBook::getTitle, keyword)
                        .or().like(ContentBook::getIntro, keyword))
                // 默认按最近更新排序
                .orderByDesc(ContentBook::getUpdateTime);
        // 四种排序模式：upddate 默认 / new 新书 / hot 热书 / score 高分
        if ("new".equalsIgnoreCase(sort)) {
            query = query.orderByDesc(ContentBook::getCreateTime);
        } else if ("hot".equalsIgnoreCase(sort)) {
            query = query.orderByDesc(ContentBook::getVisitCount);
        } else if ("score".equalsIgnoreCase(sort)) {
            query = query.orderByDesc(ContentBook::getScore);
        }
        IPage<ContentBook> result = bookMapper.selectPage(page, query);
        List<BookCardVO> records = result.getRecords().stream().map(assembler::toCard).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 取书籍实体，不存在抛 NOT_FOUND。 */
    public ContentBook getEntity(Long id) {
        // 按主键直接查库（不走缓存，供管理端/内部逻辑用最新值）
        ContentBook book = bookMapper.selectById(id);
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        return book;
    }

    /** 书籍详情（带二级缓存，TTL 5 分钟）；portalOnly 时未上架视为不存在。 */
    public BookDetailVO detail(Long id, boolean portalOnly) {
        // 缓存 key 按书籍 ID 隔离，L1 Caffeine 未命中自动落到 L2 Redis
        String key = "rv:book:" + id;
        BookDetailVO cached = cache.get(key, BookDetailVO.class);
        if (cached != null) {
            // 命中直接返回，不再查库
            return cached;
        }
        ContentBook book = bookMapper.selectById(id);
        if (book == null || (portalOnly && !"ON_SHELF".equals(book.getStatus()))) {
            // 门户侧未上架书籍对读者不可见，等同于不存在
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在或未上架");
        }
        BookDetailVO vo = assembler.toDetail(book);
        // 回源结果写回二级缓存，TTL 300s（put 内部叠加随机偏移防雪崩）
        cache.put(key, vo, 300);
        return vo;
    }

    /** 门户详情入口：返回缓存详情的同时自增访问量（DB 条件更新）并记录排行榜点击。 */
    public BookDetailVO portalDetail(Long id) {
        // 先走带缓存的详情读取，命中缓存时此行开销极小
        BookDetailVO detail = detail(id, true);
        try {
            // 访问量用 SQL 自增而非"读改写"，避免并发覆盖计数
            bookMapper.update(null, Wrappers.<ContentBook>lambdaUpdate()
                    .eq(ContentBook::getId, id)
                    .setSql("visit_count = visit_count + 1"));
        } catch (Exception ignored) {
            // 计数失败静默：访问量属弱一致指标，不能阻塞阅读主流程
        }
        // 点击同步写入 Redis 排行榜（日榜 + 总榜），失败同样静默
        rankService.recordClick(id);
        return detail;
    }

    /** 首页聚合：分类树 + 新书 + 热书 + 总榜前五，整包缓存 60 秒。 */
    public HomeVO home() {
        // 首页是门户流量入口，整包聚合缓存 60s，高频访问不落库
        HomeVO cached = cache.get("rv:home", HomeVO.class);
        if (cached != null) {
            return cached;
        }
        // 分类树（管理端维护，变更频率低）
        List<CategoryVO> categories = categoryService.tree();
        // 新书榜：按创建时间倒序取 8 本
        List<BookCardVO> newBooks = bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                        .eq(ContentBook::getStatus, "ON_SHELF")
                        .orderByDesc(ContentBook::getCreateTime)
                        .last("limit 8"))
                .stream().map(assembler::toCard).toList();
        // 热书榜：按访问量倒序取 8 本
        List<BookCardVO> hotBooks = bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                        .eq(ContentBook::getStatus, "ON_SHELF")
                        .orderByDesc(ContentBook::getVisitCount)
                        .last("limit 8"))
                .stream().map(assembler::toCard).toList();
        // 总榜前五直接复用排行榜服务（Redis ZSet）
        List<RankItemVO> rankings = rankService.top("all", 5);
        HomeVO vo = new HomeVO(categories, newBooks, hotBooks, rankings);
        cache.put("rv:home", vo, 60);
        return vo;
    }

    /** 书籍目录（已发布章节摘要），缓存 5 分钟。 */
    public List<ChapterSummaryVO> chapters(Long bookId) {
        String key = "rv:book:chapters:" + bookId;
        // 泛型 TypeReference 保留 List 元素类型，避免反序列化成 LinkedHashMap
        List<ChapterSummaryVO> cached = cache.get(key, new com.fasterxml.jackson.core.type.TypeReference<>() {
        });
        if (cached != null) {
            return cached;
        }
        ContentBook book = getEntity(bookId);
        // 仅取已发布章节并按章节号升序，即读者看到的目录顺序
        List<ChapterSummaryVO> list = chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                        .eq(ContentChapter::getBookId, bookId)
                        .eq(ContentChapter::getStatus, "PUBLISHED")
                        .orderByAsc(ContentChapter::getChapterNo))
                .stream().map(c -> new ChapterSummaryVO(c.getId(), c.getChapterNo(), c.getTitle(), c.getIsVip(),
                        c.getWordCount(), c.getPublishTime()))
                .toList();
        cache.put(key, list, 300);
        return list;
    }

    /** 新建书籍：校验作者/分类存在，计数指标清零。 */
    @Transactional
    public ContentBook create(BookSaveRequest request) {
        // 外键合法性前置校验，避免脏数据入库
        ensureAuthorAndCategory(request);
        ContentBook book = new ContentBook();
        apply(book, request);
        // 计数类指标由系统维护，新建时一律清零
        book.setScore(BigDecimal.ZERO);
        book.setRatingCount(0);
        book.setVisitCount(0L);
        book.setWordCount(0);
        book.setChapterCount(0);
        book.setDeleted(0);
        if ("ON_SHELF".equals(book.getStatus())) {
            // 直接上架的书籍记发布时间，作为"新书榜"排序依据
            book.setPublishTime(LocalDateTime.now());
        }
        bookMapper.insert(book);
        // 维护作者作品数冗余字段
        authorService.refreshBookCount(book.getAuthorId());
        // 新建也可能命中旧缓存 key（如重建同 ID 场景），统一失效兜底
        evict(book.getId());
        // 返回带自增主键的完整实体
        return book;
    }

    /** 更新书籍：作者变更时同步刷新新旧两位作者的作品数。 */
    @Transactional
    public ContentBook update(Long id, BookSaveRequest request) {
        // 取出旧实体，用于比对作者是否变动
        ContentBook book = getEntity(id);
        // 校验作者/分类仍存在
        ensureAuthorAndCategory(request);
        // 记下旧作者 id，用于后续作品数联动刷新
        Long oldAuthor = book.getAuthorId();
        apply(book, request);
        // 更新为直接上架时补记发布时间（沿用旧时间不发发布场景则忽略）
        if ("ON_SHELF".equals(book.getStatus()) && book.getPublishTime() == null) {
            book.setPublishTime(LocalDateTime.now());
        }
        bookMapper.updateById(book);
        // 作者换人时新旧两位的作品数都要重算，否则一边多算一边少算
        if (!book.getAuthorId().equals(oldAuthor)) {
            authorService.refreshBookCount(oldAuthor);
            authorService.refreshBookCount(book.getAuthorId());
        }
        // 更新后立即失效相关缓存
        evict(id);
        return book;
    }

    /** 删除书籍并级联删除其章节，刷新作者作品数。 */
    @Transactional
    public void delete(Long id) {
        ContentBook book = getEntity(id);
        // 先删子表章节再删主表书籍，同事务保证不留孤儿章节
        chapterMapper.delete(Wrappers.<ContentChapter>lambdaQuery().eq(ContentChapter::getBookId, id));
        bookMapper.deleteById(id);
        // 作者作品数相应减一
        authorService.refreshBookCount(book.getAuthorId());
        evict(id);
    }

    /** 上架。 */
    @Transactional
    public void publish(Long id) {
        ContentBook book = getEntity(id);
        // 置为上架状态并补记发布时间
        book.setStatus("ON_SHELF");
        book.setPublishTime(LocalDateTime.now());
        bookMapper.updateById(book);
        evict(id);
    }

    /** 下架。 */
    @Transactional
    public void unpublish(Long id) {
        ContentBook book = getEntity(id);
        book.setStatus("OFF_SHELF");
        bookMapper.updateById(book);
        evict(id);
    }

    /**
     * 审核结果落库并发布 BOOK_AUDIT_PASSED / BOOK_AUDIT_REJECTED 领域事件，
     * 由 rv-system 的通知 Handler 异步生成站内通知（本地总线或 RabbitMQ）。
     */
    @Transactional
    public void audit(Long id, String status) {
        // 取出待审核书籍
        ContentBook book = getEntity(id);
        book.setStatus(status);
        // 审核通过（上架）时补记发布时间
        if ("ON_SHELF".equals(status)) {
            book.setPublishTime(LocalDateTime.now());
        }
        bookMapper.updateById(book);
        evict(id);
        // 审核通过/拒绝映射为不同领域事件，由 rv-system 异步生成站内通知
        String eventType = "ON_SHELF".equals(status) ? "BOOK_AUDIT_PASSED" : "BOOK_AUDIT_REJECTED";
        // 发布领域事件并携带书籍上下文，供通知 Handler 组装消息
        eventPublisher.publish(DomainEvent.of(eventType, id,
                Map.of("bookId", id, "title", book.getTitle(), "status", status)));
    }

    /** 刷新书籍冗余元数据（章节数/总字数/最新章节），章节增删改后调用。 */
    public void refreshMeta(Long bookId) {
        ContentBook book = bookMapper.selectById(bookId);
        if (book == null) {
            // 书籍不存在则无事可做
            return;
        }
        // 以已发布章节为口径重算章节数与总字数
        List<ContentChapter> chapters = chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, bookId)
                .eq(ContentChapter::getStatus, "PUBLISHED")
                .orderByAsc(ContentChapter::getChapterNo));
        // 总字数为各章节字数求和（空值按 0 计）
        int wordCount = chapters.stream().mapToInt(c -> c.getWordCount() == null ? 0 : c.getWordCount()).sum();
        book.setChapterCount(chapters.size());
        book.setWordCount(wordCount);
        // "最新章节"取编号最大的已发布章节，供书库卡片展示
        if (!chapters.isEmpty()) {
            ContentChapter last = chapters.get(chapters.size() - 1);
            book.setLastChapterId(last.getId());
            book.setLastChapterTitle(last.getTitle());
        } else {
            // 无已发布章节则清空最新章节指向
            book.setLastChapterId(null);
            book.setLastChapterTitle(null);
        }
        bookMapper.updateById(book);
        // 元数据变了，详情/目录/首页缓存全部失效
        evict(bookId);
    }

    /** 精准失效书籍相关缓存：详情、目录、首页聚合。 */
    public void evict(Long bookId) {
        cache.evict("rv:book:" + bookId);
        cache.evict("rv:book:chapters:" + bookId);
        // 首页包含新书/热书卡片，写操作后一并失效保证聚合一致
        cache.evict("rv:home");
    }

    /** 校验作者与分类存在性。 */
    private void ensureAuthorAndCategory(BookSaveRequest request) {
        // 作者必须存在于作者表，否则书籍无归属
        if (authorService.get(request.authorId()) == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "作者不存在");
        }
        // 分类必须存在于分类表，否则书库无法归类
        ContentCategory category = categoryMapper.selectById(request.categoryId());
        if (category == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "分类不存在");
        }
    }

    /** 保存请求落到实体。 */
    private void apply(ContentBook book, BookSaveRequest request) {
        // 逐字段把请求值映射到实体
        book.setTitle(request.title());
        book.setSubtitle(request.subtitle());
        book.setAuthorId(request.authorId());
        book.setCategoryId(request.categoryId());
        book.setCoverUrl(request.coverUrl());
        book.setIntro(request.intro());
        book.setIsVip(Boolean.TRUE.equals(request.isVip()));
        // 未显式传状态时默认草稿（DRAFT）
        book.setStatus(StringUtils.hasText(request.status()) ? request.status() : "DRAFT");
    }
}