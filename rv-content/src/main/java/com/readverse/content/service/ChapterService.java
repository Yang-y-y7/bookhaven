package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.content.constant.ChapterStatus;
import com.readverse.content.dto.ChapterReviewRequest;
import com.readverse.content.dto.ChapterSaveRequest;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.entity.ReaderEntitlement;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ReaderEntitlementMapper;
import com.readverse.content.vo.ChapterDetailVO;
import com.readverse.content.vo.ChapterSummaryVO;
import com.readverse.framework.cache.BloomFilterService;
import com.readverse.framework.cache.CacheProperties;
import com.readverse.framework.cache.TwoLevelCacheService;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.framework.mq.EventTypes;
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 章节服务：阅读详情（缓存链路核心）、目录、章节管理与 VIP 解锁校验、机审复核流水线。
 *
 * <p>详情读取的三级防护链（面试重点）：
 * 布隆过滤器拦截不存在的 ID（防穿透）→ 空值缓存拦截刚被删的 ID（防穿透残余）→
 * 二级缓存 Caffeine L1 / Redis L2 → MySQL 回源。
 *
 * <p>内容安全流水线：create/update/publish 三处 PUBLISHED 路径统一过 scanOrHold——
 * 未命中直接发布；命中落 PENDING_REVIEW（正常分支不抛异常，防事务回滚吞拦截），
 * 留 FLAGGED 历史并发 CHAPTER_AUDIT_FLAGGED 事件通知复核人；
 * PENDING_REVIEW → PUBLISHED 只认复核放行动作（publish 端点不放行待复核内容）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChapterService {

    private final ContentChapterMapper chapterMapper;
    private final ContentBookMapper bookMapper;
    private final ReaderEntitlementMapper entitlementMapper;
    private final BookService bookService;
    private final TwoLevelCacheService cache;
    private final BloomFilterService bloom;
    private final CacheProperties cacheProperties;
    private final SensitiveWordService sensitiveWordService;
    private final AuditLogService auditLogService;
    private final EventPublisher eventPublisher;

    /**
     * 布隆过滤器预热：应用启动时执行一次，之后每天凌晨 4 点重建
     * （@EventListener(ApplicationReadyEvent) + @Scheduled 组合在同一方法上）。
     */
    @EventListener(ApplicationReadyEvent.class)
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 4 * * ?")
    public void warmBloom() {
        try {
            // 只查 ID 列不拉正文，控制预热期间的内存与网络开销
            List<Long> ids = chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                            .select(ContentChapter::getId))
                    .stream().map(ContentChapter::getId).toList();
            // 全量重建：替换旧位图，吸收删除章节造成的误判积累
            bloom.init(ids);
        } catch (Exception e) {
            // 预热失败不阻断启动，布隆为空时详情链路会全部回源 DB，仅损失性能
            log.warn("Bloom warmup skipped: {}", e.getMessage());
        }
    }

    /**
     * 章节详情读取：布隆 → 空值缓存 → 二级缓存 → DB 回源。
     *
     * <p>链路说明：
     * <ol>
     *   <li>布隆判定"肯定不存在"直接 404，恶意 ID 不再往下走；</li>
     *   <li>正常缓存命中返回 cached=true 的 VO；</li>
     *   <li>空值缓存（null TTL 120s）防止已删章节的重复穿透打库；</li>
     *   <li>回源后组装上下章 ID，写入 L2 缓存（TTL 叠加随机偏移防雪崩由 put 方处理）。</li>
     * </ol>
     *
     * @throws BizException 章节不存在（NOT_FOUND）或 VIP 未解锁（CHAPTER_LOCKED）
     */
    public ChapterDetailVO detail(Long id) {
        // 第一级防护：布隆过滤器，肯定不存在的 ID 直接拦截
        if (!bloom.mightContain(id)) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        String key = "rv:chapter:" + id;
        ChapterDetailVO cached = cache.get(key, ChapterDetailVO.class);
        if (cached != null) {
            // 缓存 key 不含用户维度：VIP 正文进缓存后仍必须按"当前读者"鉴权，否则付费墙被缓存旁路
            if (Boolean.TRUE.equals(cached.isVip()) && !canReadVip(cached.bookId(), cached.id())) {
                throw new BizException(ErrorCode.CHAPTER_LOCKED);
            }
            return new ChapterDetailVO(cached.id(), cached.bookId(), cached.bookTitle(), cached.chapterNo(),
                    cached.title(), cached.content(), cached.isVip(), cached.wordCount(),
                    cached.prevChapterId(), cached.nextChapterId(), true);
        }
        // 第二级防护：空值缓存，短暂记住"这个 ID 确实没有"，避免反复打库
        String nullKey = "rv:chapter:null:" + id;
        if (cache.get(nullKey, String.class) != null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null || !ChapterStatus.PUBLISHED.equals(chapter.getStatus())) {
            // 未发布/不存在的章节写入空值缓存
            cache.put(nullKey, "1", cacheProperties.getNullTtlSeconds());
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        if (Boolean.TRUE.equals(chapter.getIsVip()) && !canReadVip(chapter.getBookId(), chapter.getId())) {
            throw new BizException(ErrorCode.CHAPTER_LOCKED);
        }
        // 回源组装：书名 + 上下章导航 ID
        ContentBook book = bookMapper.selectById(chapter.getBookId());
        ContentChapter prev = chapterMapper.selectOne(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, chapter.getBookId())
                .eq(ContentChapter::getStatus, ChapterStatus.PUBLISHED)
                .lt(ContentChapter::getChapterNo, chapter.getChapterNo())
                .orderByDesc(ContentChapter::getChapterNo)
                .last("limit 1"));
        ContentChapter next = chapterMapper.selectOne(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, chapter.getBookId())
                .eq(ContentChapter::getStatus, ChapterStatus.PUBLISHED)
                .gt(ContentChapter::getChapterNo, chapter.getChapterNo())
                .orderByAsc(ContentChapter::getChapterNo)
                .last("limit 1"));
        ChapterDetailVO vo = new ChapterDetailVO(chapter.getId(), chapter.getBookId(),
                book == null ? "" : book.getTitle(), chapter.getChapterNo(), chapter.getTitle(),
                chapter.getContent(), chapter.getIsVip(), chapter.getWordCount(),
                prev == null ? null : prev.getId(), next == null ? null : next.getId(), false);
        cache.put(key, vo, cacheProperties.getChapterTtlSeconds());
        return vo;
    }

    /**
     * VIP 阅读权益校验：持有单章权益或整书权益（未过期）均可阅读。
     *
     * <p>入参只要 (bookId, chapterId) 而不是章节实体：缓存命中路径手里只有 VO，
     * 没有实体可传。两条路径（缓存命中 / DB 回源）共用这一个谓词，语义不会漂移。
     */
    private boolean canReadVip(Long bookId, Long chapterId) {
        Long userId = SecurityUtils.getUserIdOrNull();
        // 未登录用户视为无任何权益
        if (userId == null) {
            return false;
        }
        // 先查单章权益：(用户, CHAPTER, 章节ID) 且未过期
        Long chapterEntitlement = entitlementMapper.selectCount(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, "CHAPTER")
                .eq(ReaderEntitlement::getTargetId, chapterId)
                .eq(ReaderEntitlement::getStatus, 1)
                .and(q -> q.isNull(ReaderEntitlement::getExpireTime)
                        .or().gt(ReaderEntitlement::getExpireTime, LocalDateTime.now())));
        if (chapterEntitlement != null && chapterEntitlement > 0) {
            return true;
        }
        // 单章无权益再查整书权益：整书解锁可读该书全部 VIP 章节
        Long bookEntitlement = entitlementMapper.selectCount(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, "BOOK")
                .eq(ReaderEntitlement::getTargetId, bookId)
                .eq(ReaderEntitlement::getStatus, 1)
                .and(q -> q.isNull(ReaderEntitlement::getExpireTime)
                        .or().gt(ReaderEntitlement::getExpireTime, LocalDateTime.now())));
        return bookEntitlement != null && bookEntitlement > 0;
    }

    /**
     * 管理端：按书籍列出章节（含未发布/待复核）；status 可选过滤（如 PENDING_REVIEW 待复核），
     * 缺省（空串/null）不过滤，保持原单书管理行为不变。
     */
    public List<ContentChapter> adminList(Long bookId, String status) {
        return chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                .eq(bookId != null, ContentChapter::getBookId, bookId)
                .eq(StringUtils.hasText(status), ContentChapter::getStatus, status)
                .orderByAsc(ContentChapter::getChapterNo));
    }

    /**
     * 新建章节：校验章节号唯一 → 机审分流 → 同步布隆注册 + 刷新书籍元数据。
     * 未命中直接 PUBLISHED 落库（不引入多余中间 UPDATE，章节元数据统计只认 PUBLISHED）；
     * 命中落 PENDING_REVIEW 并发复核通知。
     */
    @Transactional
    public ContentChapter create(ChapterSaveRequest request) {
        ContentBook book = bookMapper.selectById(request.bookId());
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        // 同一本书章节号唯一，重复即业务冲突
        Long exists = chapterMapper.selectCount(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, request.bookId())
                .eq(ContentChapter::getChapterNo, request.chapterNo()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "章节号已存在");
        }
        ContentChapter chapter = new ContentChapter();
        apply(chapter, request);
        chapter.setDeleted(0);
        List<String> hits = sensitiveWordService.scan(request.content());
        if (hits.isEmpty()) {
            chapter.setStatus(ChapterStatus.PUBLISHED);
            chapter.setPublishTime(LocalDateTime.now());
        } else {
            // 机审命中：拦截进待复核（正常分支不抛异常，防事务回滚吞拦截）
            chapter.setStatus(ChapterStatus.PENDING_REVIEW);
        }
        chapterMapper.insert(chapter);
        // 新章节立即注册布隆：晚于下一次读者访问就可能被防穿透链路误杀
        bloom.add(chapter.getId());
        // 章节数/总字数/最新章节冗余字段同步刷新
        bookService.refreshMeta(chapter.getBookId());
        if (!hits.isEmpty()) {
            flagForReview(chapter, book, hits, "NONE");
        }
        return chapter;
    }

    /**
     * 更新章节：机审分流后失效两级缓存（正文 + 空值标记）。
     * 未命中保持/回到 PUBLISHED（既有语义：编辑即发布）；已发布章节命中转 PENDING_REVIEW
     * 时依赖本方法既有的双缓存清理实现"立即不可见"（正文缓存 TTL 1800s，缺失清理将延迟 30 分钟）。
     */
    @Transactional
    public ContentChapter update(Long id, ChapterSaveRequest request) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        // 章节号唯一校验排除自身（ne id），允许不改章节号的普通更新
        Long exists = chapterMapper.selectCount(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, request.bookId())
                .eq(ContentChapter::getChapterNo, request.chapterNo())
                .ne(ContentChapter::getId, id));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "章节号已存在");
        }
        String fromStatus = chapter.getStatus();
        apply(chapter, request);
        List<String> hits = sensitiveWordService.scan(request.content());
        // 状态守卫：编辑不是发布动作。只有本来就在架且新内容干净的章节保持发布；
        // 待复核保持待复核、已驳回保持草稿——上线必须走 publish 端点（它才要求 content:chapter:publish）。
        if (!hits.isEmpty()) {
            chapter.setStatus(ChapterStatus.PENDING_REVIEW);
        } else if (ChapterStatus.PUBLISHED.equals(fromStatus)) {
            chapter.setStatus(ChapterStatus.PUBLISHED);
        } else {
            chapter.setStatus(fromStatus);
        }
        chapterMapper.updateById(chapter);
        bloom.add(chapter.getId());
        // 正文缓存与空值标记都要清：不清正文缓存读者读到旧内容，不清空值标记可能残留误拦
        cache.evict("rv:chapter:" + id);
        cache.evict("rv:chapter:null:" + id);
        bookService.refreshMeta(chapter.getBookId());
        if (!hits.isEmpty()) {
            flagForReview(chapter, bookMapper.selectById(chapter.getBookId()), hits, fromStatus);
        }
        return chapter;
    }

    /** 删除章节并失效相关缓存。 */
    @Transactional
    public void delete(Long id) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            return;
        }
        chapterMapper.deleteById(id);
        // 删除后正文缓存与空值标记同步清掉；下次访问落入空值缓存短暂挡穿透
        cache.evict("rv:chapter:" + id);
        cache.evict("rv:chapter:null:" + id);
        bookService.refreshMeta(chapter.getBookId());
    }

    /**
     * 发布章节：仅 DRAFT 可发布（PUBLISHED 幂等重发布维持既有行为），且必须再过一次机审不绕过扫描。
     * PENDING_REVIEW 拒绝发布（AUDIT_STATE_ILLEGAL）——放行只认复核动作。
     *
     * @return 落库后的章节状态（PUBLISHED / PENDING_REVIEW）
     */
    @Transactional
    public String publish(Long id) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        if (!ChapterStatus.canPublish(chapter.getStatus())) {
            throw new BizException(ErrorCode.AUDIT_STATE_ILLEGAL, "待复核章节需先通过复核后发布");
        }
        List<String> hits = sensitiveWordService.scan(chapter.getContent());
        String fromStatus = chapter.getStatus();
        if (!hits.isEmpty()) {
            chapter.setStatus(ChapterStatus.PENDING_REVIEW);
            chapterMapper.updateById(chapter);
            // 待复核不可读：双 key 都清，立即可见性生效
            cache.evict("rv:chapter:" + id);
            cache.evict("rv:chapter:null:" + id);
            flagForReview(chapter, bookMapper.selectById(chapter.getBookId()), hits, fromStatus);
            return ChapterStatus.PENDING_REVIEW;
        }
        chapter.setStatus(ChapterStatus.PUBLISHED);
        if (chapter.getPublishTime() == null) {
            chapter.setPublishTime(LocalDateTime.now());
        }
        chapterMapper.updateById(chapter);
        // 发布即可被读者访问：注册布隆并清掉正文缓存与空值标记（补齐既有单清漏洞）
        bloom.add(id);
        cache.evict("rv:chapter:" + id);
        cache.evict("rv:chapter:null:" + id);
        bookService.refreshMeta(chapter.getBookId());
        return ChapterStatus.PUBLISHED;
    }

    /**
     * 复核待审章节：APPROVE → PUBLISHED（补发布时间 + 双缓存失效）；
     * REJECT → DRAFT（可改后重新发布），驳回必须填写备注。
     *
     * @return 落库后的章节状态
     */
    @Transactional
    public String review(Long id, ChapterReviewRequest request) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        if (!ChapterStatus.canReview(chapter.getStatus())) {
            throw new BizException(ErrorCode.AUDIT_STATE_ILLEGAL, "仅待复核章节可以复核");
        }
        Long operatorId = SecurityUtils.getUserIdOrNull();
        if ("APPROVE".equals(request.action())) {
            chapter.setStatus(ChapterStatus.PUBLISHED);
            chapter.setPublishTime(LocalDateTime.now());
            chapterMapper.updateById(chapter);
            // 放行立即对读者可见：布隆注册 + 正文与空值双缓存失效
            bloom.add(id);
            cache.evict("rv:chapter:" + id);
            cache.evict("rv:chapter:null:" + id);
            bookService.refreshMeta(chapter.getBookId());
            auditLogService.record(AuditLogService.BIZ_CHAPTER, id, "REVIEW_PASSED",
                    operatorId, ChapterStatus.PENDING_REVIEW, ChapterStatus.PUBLISHED, request.remark());
            return ChapterStatus.PUBLISHED;
        }
        if (!StringUtils.hasText(request.remark())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "驳回必须填写备注");
        }
        chapter.setStatus(ChapterStatus.DRAFT);
        chapterMapper.updateById(chapter);
        cache.evict("rv:chapter:" + id);
        cache.evict("rv:chapter:null:" + id);
        bookService.refreshMeta(chapter.getBookId());
        auditLogService.record(AuditLogService.BIZ_CHAPTER, id, "REVIEW_REJECTED",
                operatorId, ChapterStatus.PENDING_REVIEW, ChapterStatus.DRAFT, request.remark());
        return ChapterStatus.DRAFT;
    }

    /** 机审命中统一处置：留 FLAGGED 历史 + 发复核通知事件（bizId=bookId，供通知落库定位书籍）。 */
    private void flagForReview(ContentChapter chapter, ContentBook book, List<String> hits, String fromStatus) {
        Long operatorId = SecurityUtils.getUserIdOrNull();
        String operatorNickname = "";
        var loginUser = SecurityUtils.getLoginUserOrNull();
        if (loginUser != null) {
            operatorNickname = loginUser.getNickname();
        }
        String hitWords = String.join("、", hits);
        auditLogService.record(AuditLogService.BIZ_CHAPTER, chapter.getId(), "FLAGGED",
                operatorId, fromStatus, ChapterStatus.PENDING_REVIEW, hitWords);
        eventPublisher.publish(DomainEvent.of(EventTypes.CHAPTER_AUDIT_FLAGGED, chapter.getBookId(),
                Map.of("chapterId", chapter.getId(),
                        "bookId", chapter.getBookId(),
                        "title", book == null ? "" : book.getTitle(),
                        "hitWords", hitWords,
                        "operatorId", operatorId == null ? 0L : operatorId,
                        "operatorNickname", operatorNickname)));
        log.info("Chapter {} flagged by sensitive words [{}], held for review", chapter.getId(), hitWords);
    }

    /** 保存请求落到实体：字数按去空白后的内容长度计算。状态不由请求决定（机审/复核专用）。 */
    private void apply(ContentChapter chapter, ChapterSaveRequest request) {
        chapter.setBookId(request.bookId());
        chapter.setChapterNo(request.chapterNo());
        chapter.setTitle(request.title());
        chapter.setContent(request.content());
        chapter.setWordCount(request.content() == null ? 0 : request.content().replaceAll("\\s", "").length());
        chapter.setIsVip(Boolean.TRUE.equals(request.isVip()));
    }

    /** 门户目录：已发布章节摘要列表。 */
    public List<ChapterSummaryVO> summaries(Long bookId) {
        return adminList(bookId, null).stream()
                .map(c -> new ChapterSummaryVO(c.getId(), c.getChapterNo(), c.getTitle(), c.getIsVip(),
                        c.getWordCount(), c.getPublishTime()))
                .toList();
    }

    /** 取章节实体，不存在抛 NOT_FOUND。 */
    public ContentChapter getEntity(Long id) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        return chapter;
    }

    /** 章节是否存在。 */
    public boolean exists(Long id) {
        return id != null && chapterMapper.selectById(id) != null;
    }

    /** 全部章节 ID（布隆预热/重建用）。 */
    public List<Long> allIds() {
        return chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery().select(ContentChapter::getId))
                .stream().map(ContentChapter::getId).filter(Objects::nonNull).toList();
    }
}
