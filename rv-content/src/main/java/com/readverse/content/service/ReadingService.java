// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.content.dto.ReadRecordRequest;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.entity.ReaderBookshelf;
import com.readverse.content.entity.ReaderReadRecord;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ReaderBookshelfMapper;
import com.readverse.content.mapper.ReaderReadRecordMapper;
import com.readverse.content.vo.BookshelfItemVO;
import com.readverse.content.vo.ReadRecordVO;
import com.readverse.framework.mq.DomainEvent;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.content.constant.BookStatus;
import com.readverse.framework.mq.EventTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 阅读行为服务：书架、阅读进度、阅读事件发布。
 *
 * <p>每次保存阅读进度会同步更新书架"最近阅读"信息，并发布 CHAPTER_READ
 * 领域事件（异步驱动日统计与排行榜点击计数），主流程与统计解耦。
 */
@Service
@RequiredArgsConstructor
public class ReadingService {

    // 书架表读写
    private final ReaderBookshelfMapper bookshelfMapper;
    // 阅读记录表读写
    private final ReaderReadRecordMapper readRecordMapper;
    // 章节表（校验章节归属）
    private final ContentChapterMapper chapterMapper;
    // 书籍服务（取书籍实体）
    private final BookService bookService;
    // 书籍视图组装器（书架卡片）
    private final BookAssembler assembler;
    // 事件发布器（阅读事件）
    private final EventPublisher eventPublisher;

    /** 当前用户书架列表（按最近阅读时间倒序，附书籍卡片与最后阅读章节）。 */
    public List<BookshelfItemVO> bookshelf(Long userId) {
        // 查用户书架条目，按更新时间倒序
        List<ReaderBookshelf> shelves = bookshelfMapper.selectList(Wrappers.<ReaderBookshelf>lambdaQuery()
                .eq(ReaderBookshelf::getUserId, userId)
                .orderByDesc(ReaderBookshelf::getUpdateTime));
        // 每条书架记录转 VO：书籍卡片 + 最后章节信息
        return shelves.stream().map(shelf -> {
            ContentBook book = bookService.getEntity(shelf.getBookId());
            return new BookshelfItemVO(assembler.toCard(book), shelf.getLastChapterId(),
                    shelf.getLastChapterNo(), shelf.getUpdateTime());
        }).toList();
    }

    /** 加入书架（已存在时幂等返回）。
     * @throws BizException 书籍未上架 */
    @Transactional
    public void add(Long userId, Long bookId) {
        // 查书籍实体
        ContentBook book = bookService.getEntity(bookId);
        // 只允许加入上架书籍
        if (!BookStatus.ON_SHELF.equals(book.getStatus())) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍未上架");
        }
        // 查是否已收藏
        Long exists = bookshelfMapper.selectCount(Wrappers.<ReaderBookshelf>lambdaQuery()
                .eq(ReaderBookshelf::getUserId, userId)
                .eq(ReaderBookshelf::getBookId, bookId));
        // 已收藏：幂等返回
        if (exists != null && exists > 0) {
            return;
        }
        // 构造书架条目并入库
        ReaderBookshelf shelf = new ReaderBookshelf();
        shelf.setUserId(userId);
        shelf.setBookId(bookId);
        bookshelfMapper.insert(shelf);
    }

    /** 移出书架。 */
    @Transactional
    public void remove(Long userId, Long bookId) {
        // 按用户+书籍删除书架条目
        bookshelfMapper.delete(Wrappers.<ReaderBookshelf>lambdaQuery()
                .eq(ReaderBookshelf::getUserId, userId)
                .eq(ReaderBookshelf::getBookId, bookId));
    }

    /** 查询某本书的阅读进度记录，无记录返回 null。 */
    public ReadRecordVO getRecord(Long userId, Long bookId) {
        // 按用户+书籍查进度记录
        ReaderReadRecord record = readRecordMapper.selectOne(Wrappers.<ReaderReadRecord>lambdaQuery()
                .eq(ReaderReadRecord::getUserId, userId)
                .eq(ReaderReadRecord::getBookId, bookId));
        // 无记录返回 null
        return record == null ? null : toVO(record);
    }

    /**
     * 保存阅读进度：upsert 进度记录（阅读秒数累加）→ 同步书架最近阅读 →
     * 发布 CHAPTER_READ 事件（异步统计，不阻塞主流程）。
     *
     * @throws BizException 章节与书籍不匹配
     */
    @Transactional
    public ReadRecordVO saveRecord(Long userId, ReadRecordRequest request) {
        // 校验章节存在且归属于请求中的书籍，防止跨书伪造进度
        ContentChapter chapter = chapterMapper.selectById(request.chapterId());
        if (chapter == null || !chapter.getBookId().equals(request.bookId())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "章节与书籍不匹配");
        }
        // 一人一书仅一条进度记录：先查再决定插入或累加（upsert 语义）
        ReaderReadRecord record = readRecordMapper.selectOne(Wrappers.<ReaderReadRecord>lambdaQuery()
                .eq(ReaderReadRecord::getUserId, userId)
                .eq(ReaderReadRecord::getBookId, request.bookId()));
        // 进度 null 兜底 0
        BigDecimal progress = request.progress() == null ? BigDecimal.ZERO : request.progress();
        // 阅读秒数 null 兜底 0
        int readSeconds = request.readSeconds() == null ? 0 : request.readSeconds();
        if (record == null) {
            // 首次上报：插入进度记录
            record = new ReaderReadRecord();
            record.setUserId(userId);
            record.setBookId(request.bookId());
            record.setChapterId(request.chapterId());
            // 章节序号缺省取库中真实序号
            record.setChapterNo(request.chapterNo() == null ? chapter.getChapterNo() : request.chapterNo());
            record.setProgress(progress);
            record.setReadSeconds(readSeconds);
            readRecordMapper.insert(record);
        } else {
            // 后续上报：覆盖章节/进度，阅读秒数累加而非覆盖
            record.setChapterId(request.chapterId());
            record.setChapterNo(request.chapterNo() == null ? chapter.getChapterNo() : request.chapterNo());
            record.setProgress(progress);
            record.setReadSeconds((record.getReadSeconds() == null ? 0 : record.getReadSeconds()) + readSeconds);
            readRecordMapper.updateById(record);
        }
        // 同步书架"最近阅读"，不在书架的书自动加入
        updateShelf(userId, request.bookId(), chapter);
        // 发布 CHAPTER_READ 事件：日统计与排行榜消费，主流程不等待统计结果
        eventPublisher.publish(DomainEvent.of(EventTypes.CHAPTER_READ, request.bookId(),
                Map.of("userId", userId, "bookId", request.bookId(), "chapterId", request.chapterId())));
        return toVO(record);
    }

    /** 书架"最近阅读"联动更新（不在书架的书自动加入）。 */
    private void updateShelf(Long userId, Long bookId, ContentChapter chapter) {
        // 查该书是否已在书架
        ReaderBookshelf shelf = bookshelfMapper.selectOne(Wrappers.<ReaderBookshelf>lambdaQuery()
                .eq(ReaderBookshelf::getUserId, userId)
                .eq(ReaderBookshelf::getBookId, bookId));
        if (shelf == null) {
            // 未收藏过：阅读行为隐式加入书架，并记录当前章节
            shelf = new ReaderBookshelf();
            shelf.setUserId(userId);
            shelf.setBookId(bookId);
            shelf.setLastChapterId(chapter.getId());
            shelf.setLastChapterNo(chapter.getChapterNo());
            bookshelfMapper.insert(shelf);
        } else {
            // 已在书架：仅推进"最后阅读章节"与更新时间
            shelf.setLastChapterId(chapter.getId());
            shelf.setLastChapterNo(chapter.getChapterNo());
            shelf.setUpdateTime(LocalDateTime.now());
            bookshelfMapper.updateById(shelf);
        }
    }

    /** 进度记录转 VO。 */
    private ReadRecordVO toVO(ReaderReadRecord record) {
        return new ReadRecordVO(record.getBookId(), record.getChapterId(), record.getChapterNo(),
                record.getProgress(), record.getReadSeconds(), record.getUpdateTime());
    }
}
