// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.content.entity.BookRating;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.BookRatingMapper;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.vo.RatingSummaryVO;
import com.readverse.framework.cache.TwoLevelCacheService;
import com.readverse.framework.lock.DistributedLock;
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 评分服务：一人一条可改评分，聚合均分写入书籍表。
 *
 * <p>并发设计（面试重点）：同一本书的均分重算用 Redisson 分布式锁
 * （key=rating:{bookId}，等待 3s / 租期 10s）串行化，
 * 避免"读全量评分 → 计算均值 → 回写"在并发评分下相互覆盖；
 * 重算完成后精准失效书详情与首页缓存。
 */
@Service
@RequiredArgsConstructor
public class RatingService {

    // 评分记录读写
    private final BookRatingMapper ratingMapper;
    // 书籍表（冗余存均分与人数）
    private final ContentBookMapper bookMapper;
    // 分布式锁（串行化均分重算）
    private final DistributedLock lock;
    // 两级缓存（写后失效）
    private final TwoLevelCacheService cache;

    /**
     * 打分 / 改分：评分记录 upsert 后持锁重算均分。
     *
     * @throws BizException 书籍不存在
     */
    @Transactional
    public RatingSummaryVO rate(Long bookId, int score) {
        // 取当前登录用户（未登录抛异常）
        Long userId = SecurityUtils.requireUserId();
        // 查书籍是否存在
        ContentBook book = bookMapper.selectById(bookId);
        // 书籍不存在：抛 404 业务异常
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        // 一人一书一条评分：已有记录则改分（upsert 语义）——查本人对本书的评分
        BookRating rating = ratingMapper.selectOne(Wrappers.<BookRating>lambdaQuery()
                .eq(BookRating::getUserId, userId)
                .eq(BookRating::getBookId, bookId));
        if (rating == null) {
            // 首次打分：插入评分记录
            rating = new BookRating();
            rating.setUserId(userId);
            rating.setBookId(bookId);
            rating.setScore(score);
            ratingMapper.insert(rating);
        } else {
            // 改分：只覆盖 score，不改创建时间
            rating.setScore(score);
            ratingMapper.updateById(rating);
        }
        // 分布式锁串行化重算：避免并发评分的"读-算-写"相互覆盖
        // 等待 3s 拿锁，租期 10s 自动释放防死锁
        lock.execute("rating:" + bookId, 3, 10, () -> {
            // 锁内重算均分
            recompute(bookId);
            return null;
        });
        // 重算完成后返回最新概览（含本人当前评分）
        return summary(bookId);
    }

    /** 评分概览：均分 + 评分人数 + 当前用户自己的评分。 */
    public RatingSummaryVO summary(Long bookId) {
        // 查书籍（取冗余的均分/人数）
        ContentBook book = bookMapper.selectById(bookId);
        // 书籍不存在：抛 404
        if (book == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "书籍不存在");
        }
        // 均分与人数直接读书籍表冗余字段，避免全量评分聚合
        // 取当前用户（可为空，支持匿名浏览）
        Long userId = SecurityUtils.getUserIdOrNull();
        // 默认无本人评分
        Integer myScore = null;
        if (userId != null) {
            // 已登录时附带本人评分，前端高亮"我的评分"
            BookRating rating = ratingMapper.selectOne(Wrappers.<BookRating>lambdaQuery()
                    .eq(BookRating::getUserId, userId)
                    .eq(BookRating::getBookId, bookId));
            // 无记录返回 null
            myScore = rating == null ? null : rating.getScore();
        }
        // 均分/人数 null 兜底 0 + 本人评分
        return new RatingSummaryVO(book.getScore() == null ? 0 : book.getScore().doubleValue(),
                book.getRatingCount() == null ? 0 : book.getRatingCount(), myScore);
    }

    /** 全量重算均分（简单可靠，评分量级小不做增量），并失效相关缓存。 */
    public void recompute(Long bookId) {
        // 拉全量评分求均值：量级可控，比增量统计更不容易出脏数据
        List<BookRating> ratings = ratingMapper.selectList(Wrappers.<BookRating>lambdaQuery()
                .eq(BookRating::getBookId, bookId));
        // 评分人数
        int count = ratings.size();
        // 求均值，无评分时为 0
        double average = ratings.stream().mapToInt(BookRating::getScore).average().orElse(0);
        // 只更新评分两列（updateById 仅带非空字段），不覆盖书籍其他字段
        ContentBook update = new ContentBook();
        update.setId(bookId);
        update.setRatingCount(count);
        // 均分保留 2 位小数（四舍五入）
        update.setScore(BigDecimal.valueOf(average).setScale(2, RoundingMode.HALF_UP));
        bookMapper.updateById(update);
        // 评分变了：书详情与首页聚合缓存都要失效
        cache.evict("rv:book:" + bookId);
        cache.evict("rv:home");
    }
}
