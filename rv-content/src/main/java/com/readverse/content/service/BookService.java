// 内容域服务包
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
import com.readverse.content.mapper.StatBookClickMapper;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
import com.readverse.content.vo.CategoryVO;
import com.readverse.content.vo.ChapterSummaryVO;
import com.readverse.content.vo.HomeVO;
import com.readverse.content.vo.RankItemVO;
import com.readverse.framework.cache.TwoLevelCacheService;
import com.readverse.content.constant.BookStatus;
import com.readverse.content.constant.ChapterStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 书籍服务：门户查询（带缓存）、管理端 CRUD、上下架、审核事件发布、元数据刷新。
 *
 * <p>缓存策略：书详情 / 目录 / 首页聚合各占一个缓存 key，
 * 任何写操作后统一走 {@link #evict(Long)} 精准失效，避免脏读。
 * 访问量自增与排行榜点击记录失败静默，不影响阅读主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookService {

    // 书籍表读写
    private final ContentBookMapper bookMapper;
    // 章节表（目录查询、级联删除、元数据重算）
    private final ContentChapterMapper chapterMapper;
    // 分类表（校验分类存在）
    private final ContentCategoryMapper categoryMapper;
    // 按日点击事实表
    private final StatBookClickMapper clickMapper;
    // 作者服务（校验、作品数刷新）
    private final AuthorService authorService;
    // 分类服务（首页分类树）
    private final CategoryService categoryService;
    // 书籍视图组装器
    private final BookAssembler assembler;
    // 排行榜服务（首页总榜、点击记录）
    private final RankService rankService;
    // 两级缓存
    private final TwoLevelCacheService cache;
    // 敏感词服务（元数据机审）
    private final SensitiveWordService sensitiveWordService;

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
                .eq(ContentBook::getStatus, BookStatus.ON_SHELF)
                .eq(categoryId != null, ContentBook::getCategoryId, categoryId)
                // 关键词同时命中书名或简介
                .and(StringUtils.hasText(keyword), q -> q
                        .like(ContentBook::getTitle, keyword)
                        .or().like(ContentBook::getIntro, keyword))
                // 默认按最近更新排序
                .orderByDesc(ContentBook::getUpdateTime);
        // 四种排序模式：update 默认 / new 新书 / hot 热书 / score 高分
        if ("new".equalsIgnoreCase(sort)) {
            // 新书：按创建时间倒序
            query = query.orderByDesc(ContentBook::getCreateTime);
        } else if ("hot".equalsIgnoreCase(sort)) {
            // 热书：按访问量倒序
            query = query.orderByDesc(ContentBook::getVisitCount);
        } else if ("score".equalsIgnoreCase(sort)) {
            // 高分：按评分倒序
            query = query.orderByDesc(ContentBook::getScore);
        }
        // 执行分页查询
        IPage<ContentBook> result = bookMapper.selectPage(page, query);
        // 实体转卡片 VO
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
        String key = detailKey(id);
        // 两级缓存读取
        BookDetailVO cached = cache.get(key, BookDetailVO.class);
        if (cached != null) {
            // 命中直接返回，不再查库
            return cached;
        }
        // 未命中：回源查库
        ContentBook book = bookMapper.selectById(id);
        // portalOnly 时未上架书籍对读者不可见
        if (book == null || (portalOnly && !BookStatus.ON_SHELF.equals(book.getStatus()))) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在或未上架");
        }
        // 实体转详情 VO
        BookDetailVO vo = assembler.toDetail(book);
        // 回源结果写回二级缓存，TTL 300s（put 内部叠加随机偏移防雪崩）
        cache.put(key, vo, 300);
        return vo;
    }

    /** 门户详情入口：返回缓存详情的同时记录三条计数（累计访问量、按日点击事实、实时榜单增量）。 */
    public BookDetailVO portalDetail(Long id) {
        // 先走带缓存的详情读取，命中缓存时此行开销极小
        BookDetailVO detail = detail(id, true);
        try {
            // 访问量用 SQL 自增而非"读改写"，避免并发覆盖计数；
            // 同时显式把 update_time 写回原值，压住 DDL 的 ON UPDATE —— 读详情不应推进"最近更新"排序
            bookMapper.update(null, Wrappers.<ContentBook>lambdaUpdate()
                    .eq(ContentBook::getId, id)
                    .setSql("visit_count = visit_count + 1, update_time = update_time"));
            // 按日点击事实：首见插入、已存在则 +1（窗口榜的可重建数据源）
            clickMapper.upsertClick(LocalDate.now(), id);
            // 实时榜单增量放在事实写成功之后：事实写失败即跳过，防"Redis 有、事实无"的脏增量
            rankService.recordClick(id);
        } catch (Exception e) {
            // 计数失败不抛异常：三条都是弱一致指标，不能阻塞阅读主流程；
            // 但事实写（visit_count / 日表）失败必须在 WARN 级留痕，否则口径漂移只能靠压测发现
            log.warn("Detail click counters skipped for book {}: {}", id, e.getMessage());
        }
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
                        .eq(ContentBook::getStatus, BookStatus.ON_SHELF)
                        .orderByDesc(ContentBook::getCreateTime)
                        .last("limit 8"))
                .stream().map(assembler::toCard).toList();
        // 热书榜：按访问量倒序取 8 本
        List<BookCardVO> hotBooks = bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                        .eq(ContentBook::getStatus, BookStatus.ON_SHELF)
                        .orderByDesc(ContentBook::getVisitCount)
                        .last("limit 8"))
                .stream().map(assembler::toCard).toList();
        // 总榜前五直接复用排行榜服务（Redis ZSet）
        List<RankItemVO> rankings = rankService.top("all", 5);
        // 组装首页 VO 并写缓存
        HomeVO vo = new HomeVO(categories, newBooks, hotBooks, rankings);
        cache.put("rv:home", vo, 60);
        return vo;
    }

    /** 书籍目录（已发布章节摘要），缓存 5 分钟。 */
    public List<ChapterSummaryVO> chapters(Long bookId) {
        // 目录缓存 key 按书籍 ID 隔离
        String key = "rv:book:chapters:" + bookId;
        // 泛型 TypeReference 保留 List 元素类型，避免反序列化成 LinkedHashMap
        List<ChapterSummaryVO> cached = cache.get(key, new com.fasterxml.jackson.core.type.TypeReference<>() {
        });
        if (cached != null) {
            // 命中直接返回
            return cached;
        }
        // 确认书籍存在（顺带取最新信息）
        ContentBook book = getEntity(bookId);
        // 仅取已发布章节并按章节号升序，即读者看到的目录顺序
        List<ChapterSummaryVO> list = chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                        .eq(ContentChapter::getBookId, bookId)
                        .eq(ContentChapter::getStatus, ChapterStatus.PUBLISHED)
                        .orderByAsc(ContentChapter::getChapterNo))
                .stream().map(c -> new ChapterSummaryVO(c.getId(), c.getChapterNo(), c.getTitle(), c.getIsVip(),
                        c.getWordCount(), c.getPublishTime()))
                .toList();
        // 回源结果写缓存
        cache.put(key, list, 300);
        return list;
    }

    /** 新建书籍：元数据机审 → 外键校验 → 固定落 DRAFT（publish 为唯一上架通道）。 */
    @Transactional
    public ContentBook create(BookSaveRequest request) {
        // 元数据机审：标题与简介命中即拒绝（内部运营数据不留痕，拒绝即终）
        rejectIfSensitive(request.title(), request.intro());
        // 外键合法性前置校验，避免脏数据入库
        ensureAuthorAndCategory(request);
        // 构造书籍实体并填资料字段
        ContentBook book = new ContentBook();
        apply(book, request);
        // 创建固定落 DRAFT：上架只能走 publish 端点（封堵"请求体带状态直接上架"旁路）
        book.setStatus(BookStatus.DRAFT);
        // 计数类指标由系统维护，新建时一律清零
        book.setScore(BigDecimal.ZERO);
        book.setRatingCount(0);
        book.setVisitCount(0L);
        book.setWordCount(0);
        book.setChapterCount(0);
        book.setDeleted(0);
        // 入库
        bookMapper.insert(book);
        // 维护作者作品数冗余字段
        authorService.refreshBookCount(book.getAuthorId());
        // 新建也可能命中旧缓存 key（如重建同 ID 场景），统一失效兜底
        evict(book.getId());
        // 返回带自增主键的完整实体
        return book;
    }

    /** 更新书籍：作者变更时同步刷新新旧两位作者的作品数。状态不在此变更——编辑在架书不会被下架。 */
    @Transactional
    public ContentBook update(Long id, BookSaveRequest request) {
        // 元数据机审：标题与简介命中即拒绝
        rejectIfSensitive(request.title(), request.intro());
        // 取出旧实体，用于比对作者是否变动
        ContentBook book = getEntity(id);
        // 校验作者/分类仍存在
        ensureAuthorAndCategory(request);
        // 记下旧作者 id，用于后续作品数联动刷新
        Long oldAuthor = book.getAuthorId();
        // 只覆盖资料字段，不碰状态与计数
        apply(book, request);
        // 更新入库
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
        // 查书籍实体（取作者 ID）
        ContentBook book = getEntity(id);
        // 先删子表章节再删主表书籍，同事务保证不留孤儿章节
        chapterMapper.delete(Wrappers.<ContentChapter>lambdaQuery().eq(ContentChapter::getBookId, id));
        bookMapper.deleteById(id);
        // 作者作品数相应减一
        authorService.refreshBookCount(book.getAuthorId());
        // 失效相关缓存
        evict(id);
    }

    /** 上架。 */
    @Transactional
    public void publish(Long id) {
        // 查书籍实体
        ContentBook book = getEntity(id);
        // 置为上架状态并补记发布时间
        book.setStatus(BookStatus.ON_SHELF);
        book.setPublishTime(LocalDateTime.now());
        // 更新入库并失效缓存
        bookMapper.updateById(book);
        evict(id);
    }

    /** 下架。 */
    @Transactional
    public void unpublish(Long id) {
        // 查书籍实体
        ContentBook book = getEntity(id);
        // 置为下架状态
        book.setStatus(BookStatus.OFF_SHELF);
        // 更新入库并失效缓存
        bookMapper.updateById(book);
        evict(id);
    }

    /** 书籍元数据机审：标题与简介合并扫描，命中即抛敏感词拒绝（内部运营数据不留痕，拒绝即终）。 */
    private void rejectIfSensitive(String title, String intro) {
        // 标题与简介合并后一次扫描，null 按空串处理
        List<String> hits = sensitiveWordService.scan(
                (title == null ? "" : title) + "\n" + (intro == null ? "" : intro));
        // 命中即拒绝
        if (!hits.isEmpty()) {
            throw new BizException(ErrorCode.SENSITIVE_WORD_HIT, "标题或简介包含敏感词，请修改后保存");
        }
    }

    /** 刷新书籍冗余元数据（章节数/总字数/最新章节），章节增删改后调用。 */
    public void refreshMeta(Long bookId) {
        // 查书籍，不存在则无事可做
        ContentBook book = bookMapper.selectById(bookId);
        if (book == null) {
            // 书籍不存在则无事可做
            return;
        }
        // 以已发布章节为口径重算章节数与总字数
        List<ContentChapter> chapters = chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, bookId)
                .eq(ContentChapter::getStatus, ChapterStatus.PUBLISHED)
                .orderByAsc(ContentChapter::getChapterNo));
        // 总字数为各章节字数求和（空值按 0 计）
        int wordCount = chapters.stream().mapToInt(c -> c.getWordCount() == null ? 0 : c.getWordCount()).sum();
        // 更新章节数与总字数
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
        // 更新入库
        bookMapper.updateById(book);
        // 元数据变了，详情/目录/首页缓存全部失效
        evict(bookId);
    }

    /** 精准失效书籍相关缓存：详情、目录、首页聚合。 */
    public void evict(Long bookId) {
        // 失效详情缓存
        cache.evict(detailKey(bookId));
        // 失效目录缓存
        cache.evict("rv:book:chapters:" + bookId);
        // 首页包含新书/热书卡片，写操作后一并失效保证聚合一致
        cache.evict("rv:home");
    }

    /** 详情缓存 key（评论链路经此静态方法定位 key，避免字符串分散漂移）。 */
    public static String detailKey(Long bookId) {
        return "rv:book:" + bookId;
    }

    /**
     * 只失效书籍详情缓存——评论写操作专用。
     * 禁止走通用 {@link #evict(Long)}：其会连清首页聚合整包（rv:home），
     * 评论量将直接决定首页缓存命中率，伤及"两级缓存 + 首页聚合"门面指标。
     */
    public void evictDetail(Long bookId) {
        cache.evict(detailKey(bookId));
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
        // isVip 用 Boolean.TRUE.equals 防 null 解引用，null 视为 false
        book.setIsVip(Boolean.TRUE.equals(request.isVip()));
    }
}
