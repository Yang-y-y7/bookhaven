package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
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
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 章节服务：阅读详情（缓存链路核心）、目录、章节管理与 VIP 解锁校验。
 *
 * <p>详情读取的三级防护链（面试重点）：
 * 布隆过滤器拦截不存在的 ID（防穿透）→ 空值缓存拦截刚被删的 ID（防穿透残余）→
 * 二级缓存 Caffeine L1 / Redis L2 → MySQL 回源。
 * L2 TTL 取配置值，命中缓存时 VO 的 cached 标记置 true 便于压测验证。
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
        if (chapter == null || !"PUBLISHED".equals(chapter.getStatus())) {
            // 未发布/不存在的章节写入空值缓存
            cache.put(nullKey, "1", cacheProperties.getNullTtlSeconds());
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        if (Boolean.TRUE.equals(chapter.getIsVip()) && !canReadVip(chapter)) {
            throw new BizException(ErrorCode.CHAPTER_LOCKED);
        }
        // 回源组装：书名 + 上下章导航 ID
        ContentBook book = bookMapper.selectById(chapter.getBookId());
        ContentChapter prev = chapterMapper.selectOne(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, chapter.getBookId())
                .eq(ContentChapter::getStatus, "PUBLISHED")
                .lt(ContentChapter::getChapterNo, chapter.getChapterNo())
                .orderByDesc(ContentChapter::getChapterNo)
                .last("limit 1"));
        ContentChapter next = chapterMapper.selectOne(Wrappers.<ContentChapter>lambdaQuery()
                .eq(ContentChapter::getBookId, chapter.getBookId())
                .eq(ContentChapter::getStatus, "PUBLISHED")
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
     */
    private boolean canReadVip(ContentChapter chapter) {
        Long userId = SecurityUtils.getUserIdOrNull();
        // 未登录用户视为无任何权益
        if (userId == null) {
            return false;
        }
        // 先查单章权益：(用户, CHAPTER, 章节ID) 且未过期
        Long chapterEntitlement = entitlementMapper.selectCount(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, "CHAPTER")
                .eq(ReaderEntitlement::getTargetId, chapter.getId())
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
                .eq(ReaderEntitlement::getTargetId, chapter.getBookId())
                .eq(ReaderEntitlement::getStatus, 1)
                .and(q -> q.isNull(ReaderEntitlement::getExpireTime)
                        .or().gt(ReaderEntitlement::getExpireTime, LocalDateTime.now())));
        return bookEntitlement != null && bookEntitlement > 0;
    }

    /** 管理端：按书籍列出章节（含未发布）。 */
    public List<ContentChapter> adminList(Long bookId) {
        return chapterMapper.selectList(Wrappers.<ContentChapter>lambdaQuery()
                .eq(bookId != null, ContentChapter::getBookId, bookId)
                .orderByAsc(ContentChapter::getChapterNo));
    }

    /** 新建章节：校验章节号唯一，同步布隆注册 + 刷新书籍元数据。 */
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
        chapter.setStatus("PUBLISHED");
        chapter.setPublishTime(LocalDateTime.now());
        chapter.setDeleted(0);
        chapterMapper.insert(chapter);
        // 新章节立即注册布隆：晚于下一次读者访问就可能被防穿透链路误杀
        bloom.add(chapter.getId());
        // 章节数/总字数/最新章节冗余字段同步刷新
        bookService.refreshMeta(chapter.getBookId());
        return chapter;
    }

    /** 更新章节：更新后立即失效两级缓存（正文 + 空值标记），保证读者看到新内容。 */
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
        apply(chapter, request);
        chapterMapper.updateById(chapter);
        bloom.add(chapter.getId());
        // 正文缓存与空值标记都要清：不清正文缓存读者读到旧内容，不清空值标记可能残留误拦
        cache.evict("rv:chapter:" + id);
        cache.evict("rv:chapter:null:" + id);
        bookService.refreshMeta(chapter.getBookId());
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

    /** 发布章节：置 PUBLISHED 状态并注册布隆、失效旧缓存。 */
    @Transactional
    public void publish(Long id) {
        ContentChapter chapter = chapterMapper.selectById(id);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        chapter.setStatus("PUBLISHED");
        chapter.setPublishTime(LocalDateTime.now());
        chapterMapper.updateById(chapter);
        // 发布即可被读者访问：注册布隆并清掉旧状态缓存
        bloom.add(id);
        cache.evict("rv:chapter:" + id);
        bookService.refreshMeta(chapter.getBookId());
    }

    /** 保存请求落到实体：字数按去空白后的内容长度计算。 */
    private void apply(ContentChapter chapter, ChapterSaveRequest request) {
        chapter.setBookId(request.bookId());
        chapter.setChapterNo(request.chapterNo());
        chapter.setTitle(request.title());
        chapter.setContent(request.content());
        chapter.setWordCount(request.content() == null ? 0 : request.content().replaceAll("\\s", "").length());
        chapter.setIsVip(Boolean.TRUE.equals(request.isVip()));
        chapter.setStatus("PUBLISHED");
    }

    /** 门户目录：已发布章节摘要列表。 */
    public List<ChapterSummaryVO> summaries(Long bookId) {
        return adminList(bookId).stream()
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
