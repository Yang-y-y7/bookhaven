package com.readverse.content.service;

import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentCategoryMapper;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 书籍视图组装器：ContentBook 实体转卡片 / 详情 VO，联查作者名与分类名并做空值兜底。
 */
@Component
@RequiredArgsConstructor
public class BookAssembler {

    private final ContentAuthorMapper authorMapper;
    private final ContentCategoryMapper categoryMapper;

    /** 书籍列表卡片组装：联查作者/分类名并做兜底，供书库、书架、榜单复用。 */
    public BookCardVO toCard(ContentBook book) {
        if (book == null) {
            return null;
        }
        // 联查作者与分类名称；书籍侧只存 ID，展示名兜底防脏数据断链
        ContentAuthor author = authorMapper.selectById(book.getAuthorId());
        ContentCategory category = categoryMapper.selectById(book.getCategoryId());
        return new BookCardVO(book.getId(), book.getTitle(), book.getSubtitle(),
                author == null ? "未知作者" : author.getName(),
                category == null ? "未分类" : category.getName(),
                book.getCoverUrl(), book.getIntro(), book.getStatus(), book.getScore(),
                book.getRatingCount(), book.getVisitCount(), book.getChapterCount(), book.getWordCount(), book.getIsVip(),
                book.getLastChapterTitle(), book.getUpdateTime());
    }

    /** 书籍详情 VO 组装：比卡片多 ID 字段与发布时间，详情页/缓存回源共用。 */
    public BookDetailVO toDetail(ContentBook book) {
        if (book == null) {
            return null;
        }
        ContentAuthor author = authorMapper.selectById(book.getAuthorId());
        ContentCategory category = categoryMapper.selectById(book.getCategoryId());
        return new BookDetailVO(book.getId(), book.getTitle(), book.getSubtitle(),
                // 详情多带 authorId/categoryId，前端跳转"该作者其他作品"用
                book.getAuthorId(), author == null ? "未知作者" : author.getName(),
                book.getCategoryId(), category == null ? "未分类" : category.getName(),
                book.getCoverUrl(), book.getIntro(), book.getStatus(), book.getScore(),
                book.getRatingCount(), book.getVisitCount(), book.getWordCount(), book.getChapterCount(),
                book.getIsVip(), book.getPublishTime(), book.getLastChapterTitle(), book.getUpdateTime());
    }
}
