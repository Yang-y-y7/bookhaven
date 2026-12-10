package com.readverse.crawl.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.constant.AuthorStatus;
import com.readverse.content.constant.BookStatus;
import com.readverse.content.constant.ChapterStatus;
import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentCategoryMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.service.AuditLogService;
import com.readverse.content.service.BookService;
import com.readverse.content.service.SensitiveWordService;
import com.readverse.crawl.adapter.MockSourceAdapter;
import com.readverse.crawl.dto.CrawlSourceRequest;
import com.readverse.crawl.entity.CrawlBookMap;
import com.readverse.crawl.entity.CrawlSource;
import com.readverse.crawl.entity.CrawlTask;
import com.readverse.crawl.entity.SysJobLog;
import com.readverse.crawl.mapper.CrawlBookMapMapper;
import com.readverse.crawl.mapper.CrawlSourceMapper;
import com.readverse.crawl.mapper.CrawlTaskMapper;
import com.readverse.crawl.mapper.SysJobLogMapper;
import com.readverse.framework.cache.BloomFilterService;
import com.readverse.framework.cache.TwoLevelCacheService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.LinkedHashSet;

/**
 * 书源同步服务：书源管理、任务状态机、幂等 upsert、作业日志、失败重试。
 *
 * <p>核心设计（面试重点）：
 * <ul>
 *   <li><b>任务状态机</b>：PENDING → RUNNING → SUCCESS / FAILED，
 *       每次执行同步写 sys_job_log（起止时间、耗时、成功/失败计数），
 *       管理端可对 FAILED 任务一键重放（retryTimes 递增，maxRetry=3）；</li>
 *   <li><b>幂等映射</b>：crawl_book_map(source_id, external_book_id) 是外部书源
 *       与本地书籍的唯一映射，重复全量同步不会产生重复书籍——实测跑 3 次全量任务数据零新增；</li>
 *   <li><b>章节幂等</b>：content_chapter 按 (book_id, chapter_no) 定位，
 *       已存在则更新内容并失效该章节缓存，未存在才插入，同步后注册布隆过滤器；</li>
 *   <li><b>失败隔离</b>：单本书同步失败只计数不中断整批，最终汇总进任务状态。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrawlService {

    private final CrawlSourceMapper sourceMapper;
    private final CrawlTaskMapper taskMapper;
    private final CrawlBookMapMapper mapMapper;
    private final SysJobLogMapper jobLogMapper;
    private final ContentBookMapper bookMapper;
    private final ContentChapterMapper chapterMapper;
    private final ContentAuthorMapper authorMapper;
    private final ContentCategoryMapper categoryMapper;
    private final BookService bookService;
    private final MockSourceAdapter adapter;
    private final BloomFilterService bloom;
    private final TwoLevelCacheService cache;
    private final SensitiveWordService sensitiveWordService;
    private final AuditLogService auditLogService;

    /** 查询全部书源（按创建时间倒序）。 */
    public List<CrawlSource> sources() {
        return sourceMapper.selectList(Wrappers.<CrawlSource>lambdaQuery().orderByDesc(CrawlSource::getCreateTime));
    }

    /** 新建书源（名称唯一）。 */
    @Transactional
    public CrawlSource createSource(CrawlSourceRequest request) {
        Long exists = sourceMapper.selectCount(Wrappers.<CrawlSource>lambdaQuery().eq(CrawlSource::getName, request.name()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "书源名称已存在");
        }
        CrawlSource source = new CrawlSource();
        source.setName(request.name());
        source.setSourceType(request.sourceType() == null ? "MOCK" : request.sourceType());
        source.setBaseUrl(request.baseUrl());
        source.setConfigJson(request.configJson());
        source.setStatus(request.status() == null ? 1 : request.status());
        sourceMapper.insert(source);
        return source;
    }

    /** 更新书源配置。 */
    @Transactional
    public CrawlSource updateSource(Long id, CrawlSourceRequest request) {
        CrawlSource source = sourceMapper.selectById(id);
        if (source == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书源不存在");
        }
        source.setName(request.name());
        if (request.sourceType() != null) {
            source.setSourceType(request.sourceType());
        }
        source.setBaseUrl(request.baseUrl());
        source.setConfigJson(request.configJson());
        if (request.status() != null) {
            source.setStatus(request.status());
        }
        sourceMapper.updateById(source);
        return source;
    }

    /** 删除书源。 */
    @Transactional
    public void deleteSource(Long id) {
        sourceMapper.deleteById(id);
    }

    /** 连通性测试：返回书源可拉取的书籍数量（管理端"测试"按钮）。 */
    public int testSource(Long id) {
        getSource(id);
        return adapter.fetchBooks().size();
    }

    /** 分页查询同步任务（可按状态过滤）。 */
    public PageResult<CrawlTask> tasks(long current, long size, String state) {
        Page<CrawlTask> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        IPage<CrawlTask> result = taskMapper.selectPage(page, Wrappers.<CrawlTask>lambdaQuery()
                .eq(state != null && !state.isBlank(), CrawlTask::getState, state)
                .orderByDesc(CrawlTask::getCreateTime));
        return PageResult.of(result);
    }

    /** 分页查询作业日志（看板"采集成功率"与执行明细的数据源）。 */
    public PageResult<SysJobLog> jobLogs(long current, long size) {
        Page<SysJobLog> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        IPage<SysJobLog> result = jobLogMapper.selectPage(page, Wrappers.<SysJobLog>lambdaQuery()
                .orderByDesc(SysJobLog::getStartTime));
        return PageResult.of(result);
    }

    /** 手动触发同步任务（FULL 全量 / CHAPTER 单书章节），书源停用时拒绝。
     * @throws BizException 书源不存在或已停用 */
    @Transactional
    public CrawlTask trigger(Long sourceId, String type) {
        CrawlSource source = getSource(sourceId);
        // 停用书源拒绝触发，避免半删配置的源继续产出脏数据
        if (source.getStatus() == null || source.getStatus() != 1) {
            throw new BizException("书源已停用");
        }
        // type 缺省按 FULL 全量处理，bookId 为 null 时 CHAPTER 类型会校验拦截
        return run(source, type == null ? "FULL" : type, null, Set.of());
    }

    /** 失败任务重放：按原任务类型重新执行，retryTimes 递增；FULL 重放按失败清单跳过被拒书籍（防"失败→重试→再命中"永久循环）。
     * @throws BizException 任务不存在或正在执行中 */
    @Transactional
    public CrawlTask retry(Long taskId) {
        CrawlTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "任务不存在");
        }
        // 执行中任务禁止重放，防止同一书源并发双跑
        if ("RUNNING".equals(task.getState())) {
            throw new BizException("任务正在执行中");
        }
        // 重试计数 +1，配合 maxRetry=3 供管理端判断是否还需人工介入
        task.setRetryTimes((task.getRetryTimes() == null ? 0 : task.getRetryTimes()) + 1);
        CrawlSource source = getSource(task.getSourceId());
        // 沿用原任务类型与目标书籍：FULL 重放全量（跳过曾被机审拒绝的书），CHAPTER 重放单书（人工明确意图不跳过）
        return run(source, task.getTaskType(), task.getBookId(), parseRejectedIds(task.getMessage()));
    }

    /** 从任务 message 解析被拒书籍清单（格式 "…, rejected=extId1,extId2"），无则空集。 */
    private Set<String> parseRejectedIds(String message) {
        Set<String> rejected = new HashSet<>();
        if (message == null) {
            return rejected;
        }
        int index = message.indexOf("rejected=");
        if (index < 0) {
            return rejected;
        }
        for (String id : message.substring(index + "rejected=".length()).split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty()) {
                rejected.add(trimmed);
            }
        }
        return rejected;
    }

    /** 取书源实体，不存在抛 NOT_FOUND。 */
    private CrawlSource getSource(Long id) {
        CrawlSource source = sourceMapper.selectById(id);
        if (source == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书源不存在");
        }
        return source;
    }

    /**
     * 任务执行骨架：一次全量/增量同步任务的完整生命周期封装。
     *
     * <p>执行链（五个阶段）：
     * <ol>
     *   <li>落 crawl_task 任务记录（状态机起点 RUNNING）；</li>
     *   <li>落 sys_job_log 作业日志（RUNNING），与任务表通过状态、计数互相印证；</li>
     *   <li>按类型分发：CHAPTER=单书章节增量；FULL=逐本拉取并 upsert（单本失败隔离）；</li>
     *   <li>聚合三路统计 → 有失败计数即整体判 FAILED，明细编码进 message；</li>
     *   <li>finally 兜底：无论成败统一落终态 + 结束时间 + 耗时。</li>
     * </ol>
     *
     * <p>错误分层（三层，逐层兜底）：
     * <ul>
     *   <li>单本书失败 / 机审拒绝 → 只累加 fail 计数、进跳过清单，不中断整批；</li>
     *   <li>整批级异常（如拉书源失败）→ 外层 catch 统一落 FAILED；</li>
     *   <li>finally 的落库保证任务与日志完整可追溯，异常路径也能拿到准确耗时。</li>
     * </ul>
     *
     * @param source            当前书源实体
     * @param type              FULL=全量同步；CHAPTER=单书章节增量同步
     * @param bookId            CHAPTER 类型的目标书籍 ID（FULL 时为 null）
     * @param skipExternalIds   重试时待跳过的外部书源 ID（上次机审拒绝的书）
     * @return 已落库、带终态与统计的任务实体
     */
    private CrawlTask run(CrawlSource source, String type, Long bookId, Set<String> skipExternalIds) {
        // —— 阶段一：建任务记录 ——
        CrawlTask task = new CrawlTask();
        task.setSourceId(source.getId());
        task.setTaskType(type);
        task.setBookId(bookId);
        // 状态机起点：PENDING → RUNNING；所有新任务从 RUNNING 起步，终态交给 finally 统一写
        task.setState("RUNNING");
        // 新建任务重试从 0 开始；重放走 retry() 再 +1
        task.setRetryTimes(0);
        // 与 retry() 联动，供管理端判断是否需要人工介入
        task.setMaxRetry(3);
        task.setStartTime(LocalDateTime.now());
        taskMapper.insert(task);

        // —— 阶段二：作业日志（与任务表双写，状态与计数互相印证）——
        SysJobLog jobLog = new SysJobLog();
        // 日志名 = 任务类型 + "SyncJob"
        jobLog.setJobName(type + "SyncJob");
        jobLog.setState("RUNNING");
        jobLog.setStartTime(LocalDateTime.now());
        // 先占位，finally 里回填真实计数
        jobLog.setSuccessCount(0);
        jobLog.setFailCount(0);
        jobLogMapper.insert(jobLog);

        // 成功计数：记录成功同步的书籍数
        int success = 0;
        // 失败计数：记录失败同步的书籍数
        int fail = 0;
        // 跳过计数：记录被跳过的书籍数（上次机审拒绝的书）
        int skipped = 0;
        // 被机审拒绝的书（外部书源 ID）：整本判失败 + 清单进任务 message，供重试跳过
        Set<String> rejectedExternalIds = new LinkedHashSet<>();
        try {
            if ("CHAPTER".equals(type)) {
                // 增量分支：仅同步指定书籍的章节（人工单书重放）。
                // 机审命中会向外抛 → 落到外层 catch 整任务 FAILED（单书语境下"整本失败"即任务失败）
                success = syncChaptersForBook(source, bookId);
            } else {
                // 全量分支：逐本拉取并 upsert，单本失败只记录不抛出
                for (MockSourceAdapter.MockBook mockBook : adapter.fetchBooks()) {
                    // 跳过上次被拒清单：词库未变时被拒书必然再拒，跳过防"失败→重试→再失败"永久循环
                    if (skipExternalIds.contains(mockBook.externalId())) {
                        skipped++;
                        continue;
                    }
                    try {
                        // 同步书籍
                        upsertBook(source, mockBook);
                        success++;
                    } catch (SyncRejectedException e) {
                        // 机审拒绝：整本判失败，外部 ID 进跳过清单（供重试解析避开）
                        fail++;
                        rejectedExternalIds.add(mockBook.externalId());
                        log.warn("Sync book {} rejected by sensitive words: {}", mockBook.externalId(), e.getMessage());
                    } catch (Exception e) {
                        // 失败隔离：只计数不抛出，保证整批同步推进到底（单书失败不拖垮全量）
                        fail++;
                        log.warn("Sync book {} failed: {}", mockBook.externalId(), e.getMessage());
                    }
                }
                // 记录书源级最近同步时间，供管理端展示上次成功执行时刻
                source.setLastSyncTime(LocalDateTime.now());
                sourceMapper.updateById(source);
            }
            // —— 阶段四：汇总终态判定 ——
            // 口径：有一个失败就算整体 FAILED（明细见 message）
            task.setState(fail == 0 ? "SUCCESS" : "FAILED");
            // message 编码三路统计，是管理端展示与重试解析的数据源
            StringBuilder message = new StringBuilder("success=" + success + ", fail=" + fail);
            if (!rejectedExternalIds.isEmpty()) {
                // 被拒清单进 message，retry() 通过 "rejected=" 前缀解析回 Set
                message.append(", rejected=").append(String.join(",", rejectedExternalIds));
            }
            if (skipped > 0) {
                message.append(", skipped=").append(skipped);
            }
            task.setMessage(message.toString());
            // 任务与日志状态保持同口径
            jobLog.setState(fail == 0 ? "SUCCESS" : "FAILED");
        } catch (Exception e) {
            // —— 整批级异常（如拉书源失败）：任务与日志统一落 FAILED ——
            task.setState("FAILED");
            task.setMessage(e.getMessage());
            jobLog.setState("FAILED");
            jobLog.setMessage(e.getMessage());
            log.error("Crawl task failed", e);
        } finally {
            // —— 阶段五：状态机终点（必达代码，成败都执行）——
            LocalDateTime end = LocalDateTime.now();
            task.setEndTime(end);
            // 终态 + 结束时间落库
            taskMapper.updateById(task);
            jobLog.setEndTime(end);
            // 耗时统计放 finally：异常路径也能拿到准确 duration（不依赖成功分支）
            jobLog.setCostMs(java.time.Duration.between(jobLog.getStartTime(), end).toMillis());
            // 回填真实计数
            jobLog.setSuccessCount(success);
            jobLog.setFailCount(fail);
            logMapperUpdate(jobLog);
        }
        // 返回带终态的任务，调用方可继续做重试/统计
        return task;
    }

    private void logMapperUpdate(SysJobLog log) {
        jobLogMapper.updateById(log);
    }

    /** 增量章节同步：校验书籍在书源映射中 → 整书文本机审前置 → 逐章 diff upsert → 刷新书籍元数据。 */
    private int syncChaptersForBook(CrawlSource source, Long bookId) {
        if (bookId == null) {
            throw new BizException("章节同步必须指定 bookId");
        }
        // 先确认本地书籍与该外部书源存在映射关系，防跨源误同步
        CrawlBookMap map = mapMapper.selectOne(Wrappers.<CrawlBookMap>lambdaQuery()
                .eq(CrawlBookMap::getSourceId, source.getId())
                .eq(CrawlBookMap::getBookId, bookId));
        if (map == null) {
            throw new BizException("该书籍不在当前书源映射中");
        }
        // 按映射里的 external_book_id 从书源定位到对应书籍
        MockSourceAdapter.MockBook mockBook = adapter.fetchBooks().stream()
                .filter(b -> b.externalId().equals(map.getExternalBookId()))
                .findFirst().orElseThrow(() -> new BizException("示例源中找不到对应书籍"));
        // 机审前置：单书章节文本先整体扫描，命中记 SYNC_REJECTED 并整任务 FAILED（不碰库，旧正文保留在线）
        rejectIfSensitive(bookId, mockBook);
        int count = 0;
        // 逐章 diff upsert：已有章节无变化零写库，章节号即幂等键
        for (MockSourceAdapter.MockChapter chapter : mockBook.chapters()) {
            upsertChapter(bookId, chapter);
            count++;
        }
        // 章节变动后刷新书籍冗余元数据（章节数/总字数/最新章节）
        bookService.refreshMeta(bookId);
        return count;
    }

    /**
     * 机审前置（两阶段）：书名 + 简介 + 全部章节正文在写库前一次性扫描。
     * 命中则整本拒绝——不碰库、无回滚需求、旧正文天然保留在线，
     * 优于"先写后审+事务回滚"（避免部分章节入库后再回滚的复杂性）。
     * 命中留 SYNC_REJECTED 历史（biz_id 为已映射书籍的本地 bookId，未映射新书为 0）。
     */
    private void rejectIfSensitive(Long localBookId, MockSourceAdapter.MockBook mockBook) {
        StringBuilder text = new StringBuilder();
        text.append(mockBook.title() == null ? "" : mockBook.title()).append('\n');
        text.append(mockBook.intro() == null ? "" : mockBook.intro()).append('\n');
        for (MockSourceAdapter.MockChapter chapter : mockBook.chapters()) {
            text.append(chapter.title() == null ? "" : chapter.title()).append('\n');
            text.append(chapter.content() == null ? "" : chapter.content()).append('\n');
        }
        List<String> hits = sensitiveWordService.scan(text.toString());
        if (hits.isEmpty()) {
            return;
        }
        String hitWords = String.join("、", hits);
        auditLogService.record(AuditLogService.BIZ_CHAPTER, localBookId, "SYNC_REJECTED",
                0L, "SYNC", "REJECTED", hitWords);
        throw new SyncRejectedException("内容命中敏感词：" + hitWords);
    }

    /**
     * 单本书幂等 upsert：分类/作者查不到则自动创建 →
     * 通过映射表定位本地书籍（映射缺失时按"标题+作者"兜底找回）→
     * 新建或更新 → 维护映射表 last_sync_time → 章节逐条 upsert → 刷新元数据。
     */
    private void upsertBook(CrawlSource source, MockSourceAdapter.MockBook mockBook) {
        // 机审前置：整书文本（书名+简介+全部章节）写库前一次性扫描，命中整本拒绝不碰库
        rejectIfSensitive(resolveLocalBookId(source, mockBook), mockBook);

        // 分类不存在则自动创建（parentId=0 顶级分类），保证外键链路完整
        ContentCategory category = categoryMapper.selectOne(Wrappers.<ContentCategory>lambdaQuery()
                .eq(ContentCategory::getCode, mockBook.categoryCode()));
        if (category == null) {
            category = new ContentCategory();
            category.setParentId(0L);
            category.setName(mockBook.categoryCode());
            category.setCode(mockBook.categoryCode());
            category.setSort(0);
            category.setStatus(1);
            categoryMapper.insert(category);
        }
        // 作者同理：查不到自动建档并置审核通过状态
        ContentAuthor author = authorMapper.selectOne(Wrappers.<ContentAuthor>lambdaQuery()
                .eq(ContentAuthor::getName, mockBook.author()));
        if (author == null) {
            author = new ContentAuthor();
            author.setName(mockBook.author());
            author.setIntro("BookHaven 示例作者");
            author.setStatus(AuthorStatus.APPROVED);
            author.setBookCount(0);
            author.setDeleted(0);
            authorMapper.insert(author);
        }

        // 映射缺失时按"标题+作者"兜底找回，避免映射表意外丢失造成重复建书
        CrawlBookMap map = mapMapper.selectOne(Wrappers.<CrawlBookMap>lambdaQuery()
                .eq(CrawlBookMap::getSourceId, source.getId())
                .eq(CrawlBookMap::getExternalBookId, mockBook.externalId()));
        ContentBook book = map == null ? null : bookMapper.selectById(map.getBookId());
        if (book == null) {
            book = bookMapper.selectOne(Wrappers.<ContentBook>lambdaQuery()
                    .eq(ContentBook::getTitle, mockBook.title())
                    .eq(ContentBook::getAuthorId, author.getId())
                    .last("limit 1"));
        }
        boolean isNew = book == null;
        if (book == null) {
            // 新书：先插入拿自增 ID，再回填依赖 ID 的封面路径
            book = new ContentBook();
            book.setTitle(mockBook.title());
            book.setSubtitle("BookHaven 示例书源");
            book.setAuthorId(author.getId());
            book.setCategoryId(category.getId());
            book.setCoverUrl("https://picsum.photos/seed/readverse-" + mockBook.externalId() + "/300/420");
            book.setIntro(mockBook.intro());
            book.setStatus(BookStatus.ON_SHELF);
            book.setScore(BigDecimal.valueOf(4.2));
            book.setRatingCount(0);
            book.setVisitCount(0L);
            book.setWordCount(0);
            book.setChapterCount(0);
            book.setIsVip(false);
            book.setPublishTime(LocalDateTime.now());
            book.setDeleted(0);
            bookMapper.insert(book);
            // 封面统一走本地封面接口，需书籍 ID 拼路径，故插入后二次更新
            book.setCoverUrl("/api/portal/books/" + book.getId() + "/cover");
            bookMapper.updateById(book);
        } else {
            // 已有书：diff 跳过——简介/分类无变化的重复同步零写库；
            // **不触碰状态**：运营下架的书不会被重复同步重新上架（上架只走管理端 publish）
            boolean dirty = !Objects.equals(book.getIntro(), mockBook.intro())
                    || !Objects.equals(book.getCategoryId(), category.getId());
            if (dirty) {
                book.setIntro(mockBook.intro());
                book.setCategoryId(category.getId());
                bookMapper.updateById(book);
            }
        }

        // 维护映射表：首次建映射，后续仅刷新 last_sync_time
        if (map == null) {
            map = new CrawlBookMap();
            map.setSourceId(source.getId());
            map.setExternalBookId(mockBook.externalId());
            map.setBookId(book.getId());
            map.setLastSyncTime(LocalDateTime.now());
            mapMapper.insert(map);
        } else {
            map.setLastSyncTime(LocalDateTime.now());
            mapMapper.updateById(map);
        }
        // 章节逐条 upsert（(book_id, chapter_no) 幂等），重复同步零新增
        for (MockSourceAdapter.MockChapter chapter : mockBook.chapters()) {
            upsertChapter(book.getId(), chapter);
        }
        // 刷新书籍元数据：更新最新章节 ID/标题，统计总字数/章节数
        bookService.refreshMeta(book.getId());
        if (isNew) {
            log.info("Crawl created book {} ({})", book.getId(), book.getTitle());
        }
    }

    private void upsertChapter(Long bookId, MockSourceAdapter.MockChapter mockChapter) {
        // 唯一键幂等：按 (book_id, chapter_no) 定位，存在即 diff 更新，不存在才插入
        ContentChapter chapter = chapterMapper.selectOne(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, bookId)
                .eq(ContentChapter::getChapterNo, mockChapter.chapterNo()));
        // 字数统计：去空白后内容长度
        int newWordCount = mockChapter.content().replaceAll("\\s", "").length();
        if (chapter == null) {
            // 新章节：字数按去空白后内容长度计算
            chapter = new ContentChapter();
            chapter.setBookId(bookId);
            chapter.setChapterNo(mockChapter.chapterNo());
            chapter.setTitle(mockChapter.title());
            chapter.setContent(mockChapter.content());
            chapter.setWordCount(newWordCount);
            chapter.setIsVip(false);
            chapter.setStatus(ChapterStatus.PUBLISHED);
            chapter.setPublishTime(LocalDateTime.now());
            chapter.setDeleted(0);
            chapterMapper.insert(chapter);
            // 新章节清掉可能残留的空值标记（布隆假阳性曾让该 ID 被记为不存在），避免 120s 内误判 404
            cache.evict("rv:chapter:null:" + chapter.getId());
        } else {
            // 已有章节：diff 跳过——标题/正文/字数无变化的重复同步零写库；
            // **不触碰状态**：待复核/驳回章节不会被同步重置为发布
            boolean dirty = !Objects.equals(chapter.getContent(), mockChapter.content())
                    || !Objects.equals(chapter.getTitle(), mockChapter.title())
                    || !Objects.equals(chapter.getWordCount(), newWordCount);
            if (dirty) {
                chapter.setTitle(mockChapter.title());
                chapter.setContent(mockChapter.content());
                chapter.setWordCount(newWordCount);
                chapterMapper.updateById(chapter);
                // 正文已更新，正文与空值缓存双清，避免读者读到旧内容或残留误拦
                cache.evict("rv:chapter:" + chapter.getId());
                cache.evict("rv:chapter:null:" + chapter.getId());
            }
        }
        // 新章节注册进布隆过滤器，否则会被详情接口的防穿透链路误拦
        bloom.add(chapter.getId());
    }

    /** 按 (sourceId, externalBookId) 解析本地 bookId，未映射新书返回 0（SYNC_REJECTED 历史按整本粒度）。 */
    private Long resolveLocalBookId(CrawlSource source, MockSourceAdapter.MockBook mockBook) {
        CrawlBookMap map = mapMapper.selectOne(Wrappers.<CrawlBookMap>lambdaQuery()
                .eq(CrawlBookMap::getSourceId, source.getId())
                .eq(CrawlBookMap::getExternalBookId, mockBook.externalId()));
        return map == null || map.getBookId() == null ? 0L : map.getBookId();
    }

    /** 看板：未完成任务数（PENDING/RUNNING/RETRYING）。 */
    public long pendingCount() {
        Long count = taskMapper.selectCount(Wrappers.<CrawlTask>lambdaQuery()
                .in(CrawlTask::getState, "PENDING", "RUNNING", "RETRYING"));
        return count == null ? 0 : count;
    }

    /** 看板：采集成功率（SUCCESS 占比，百分比）。 */
    public double successRate() {
        Long total = taskMapper.selectCount(null);
        if (total == null || total == 0) {
            return 0;
        }
        Long success = taskMapper.selectCount(Wrappers.<CrawlTask>lambdaQuery().eq(CrawlTask::getState, "SUCCESS"));
        return success == null ? 0 : (success * 100.0 / total);
    }
}