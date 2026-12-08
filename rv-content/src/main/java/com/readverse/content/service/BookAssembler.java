// 内容域服务包
package com.readverse.content.service;

import com.readverse.content.entity.BookComment;
import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.mapper.BookCommentMapper;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentCategoryMapper;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 书籍视图组装器：ContentBook 实体转卡片 / 详情 VO，联查作者名与分类名并做空值兜底。
 */
@Component
@RequiredArgsConstructor
public class BookAssembler {

    // 按 ID 查作者名
    private final ContentAuthorMapper authorMapper;
    // 按 ID 查分类名
    private final ContentCategoryMapper categoryMapper;
    // 统计可见评论数
    private final BookCommentMapper commentMapper;

    /** 书籍列表卡片组装：联查作者/分类名并做兜底，供书库、书架、榜单复用。 */
    public BookCardVO toCard(ContentBook book) {
        // 空实体守卫：返回 null，由调用方决定如何处理
        if (book == null) {
            return null;
        }
        // 联查作者与分类名称；书籍侧只存 ID，展示名兜底防脏数据断链
        ContentAuthor author = authorMapper.selectById(book.getAuthorId());
        ContentCategory category = categoryMapper.selectById(book.getCategoryId());
        // 构造卡片：书籍自身字段；作者名/分类名做空值兜底
        return new BookCardVO(book.getId(), book.getTitle(), book.getSubtitle(),
                author == null ? "未知作者" : author.getName(),
                category == null ? "未分类" : category.getName(),
                book.getCoverUrl(), book.getIntro(), book.getStatus(), book.getScore(),
                book.getRatingCount(), book.getVisitCount(), book.getChapterCount(), book.getWordCount(), book.getIsVip(),
                book.getLastChapterTitle(), book.getUpdateTime());
    }

    /** 书籍详情 VO 组装：比卡片多 ID 字段与发布时间，详情页/缓存回源共用；附带可见评论数。 */
    public BookDetailVO toDetail(ContentBook book) {
        // 空实体守卫
        if (book == null) {
            return null;
        }
        ContentAuthor author = authorMapper.selectById(book.getAuthorId());
        ContentCategory category = categoryMapper.selectById(book.getCategoryId());
        // 可见评论数（正常状态且未软删）：评论写操作后由 evictDetail 失效详情缓存保持新鲜
        Long commentCount = commentMapper.selectCount(Wrappers.<BookComment>lambdaQuery()
                .eq(BookComment::getBookId, book.getId())
                .eq(BookComment::getStatus, 1)
                .eq(BookComment::getDeleted, 0));
        // 构造详情：基础字段
        return new BookDetailVO(book.getId(), book.getTitle(), book.getSubtitle(),
                // 详情多带 authorId/categoryId，前端跳转"该作者其他作品"用
                book.getAuthorId(), author == null ? "未知作者" : author.getName(),
                book.getCategoryId(), category == null ? "未分类" : category.getName(),
                book.getCoverUrl(), book.getIntro(), book.getStatus(), book.getScore(),
                book.getRatingCount(), book.getVisitCount(), book.getWordCount(), book.getChapterCount(),
                book.getIsVip(), book.getPublishTime(), book.getLastChapterTitle(), book.getUpdateTime(),
                // 评论数 null 兜底 0 并转 int
                commentCount == null ? 0 : commentCount.intValue());
    }
}
