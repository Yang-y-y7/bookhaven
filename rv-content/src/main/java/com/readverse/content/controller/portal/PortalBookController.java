package com.readverse.content.controller.portal;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.service.BookService;
import com.readverse.content.service.CategoryService;
import com.readverse.content.service.CommentService;
import com.readverse.content.service.RankService;
import com.readverse.content.service.RatingService;
import com.readverse.content.vo.BookCardVO;
import com.readverse.content.vo.BookDetailVO;
import com.readverse.content.vo.CategoryVO;
import com.readverse.content.vo.ChapterSummaryVO;
import com.readverse.content.vo.CommentThreadVO;
import com.readverse.content.vo.HomeVO;
import com.readverse.content.vo.RankItemVO;
import com.readverse.content.vo.RatingSummaryVO;
import com.readverse.framework.ratelimit.RateLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 门户书籍接口：首页聚合、书库、搜索、排行、评分概览、评论列表。
书详情接口标注 @RateLimit（IP 维度 200 req/s），是限流组件的主要接入点之一。
 */
@RestController
@RequestMapping("/api/portal")
@RequiredArgsConstructor
public class PortalBookController {

    private final BookService bookService;
    private final CategoryService categoryService;
    private final RankService rankService;
    private final RatingService ratingService;
    private final CommentService commentService;

    /** 首页聚合：分类树 + 新书 + 热书 + 总榜前五，整包走 60s 缓存。 */
    @GetMapping("/home")
    // 门户首屏入口：整包有 60s 缓存兜底，限流只挡极端刷（同 IP 60 次/秒）
    @RateLimit(key = "'home'", permits = 60, windowSeconds = 1, dimension = "IP")
    public R<HomeVO> home() {
        return R.ok(bookService.home());
    }

    /** 门户分类树：仅启用中的分类。 */
    @GetMapping("/categories/tree")
    public R<List<CategoryVO>> categories() {
        return R.ok(categoryService.tree());
    }

    /** 书库分页：分类/关键词可选，sort 支持 update/new/hot/score 四种排序。 */
    @GetMapping("/books")
    public R<PageResult<BookCardVO>> books(@RequestParam(defaultValue = "1") long current,
                                           @RequestParam(defaultValue = "12") long size,
                                           @RequestParam(required = false) Long categoryId,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(defaultValue = "update") String sort) {
        return R.ok(bookService.portalPage(current, size, categoryId, keyword, sort));
    }

    /** 书详情：走二级缓存，同时自增访问量并记录排行榜点击。 */
    @GetMapping("/books/{id}")
    // 限流示例接入点：SpEL 以书籍 ID 为 key，IP 维度 200 次/秒，防单 IP 刷详情
    @RateLimit(key = "'book:' + #id", permits = 200, windowSeconds = 1, dimension = "IP")
    public R<BookDetailVO> detail(@PathVariable Long id) {
        return R.ok(bookService.portalDetail(id));
    }

    /** 书籍目录：已发布章节摘要，缓存 5 分钟。 */
    @GetMapping("/books/{id}/chapters")
    public R<List<ChapterSummaryVO>> chapters(@PathVariable Long id) {
        return R.ok(bookService.chapters(id));
    }

    /** 搜索：复用书库查询，固定按更新时间排序。 */
    @GetMapping("/search")
    public R<PageResult<BookCardVO>> search(@RequestParam String keyword,
                                            @RequestParam(defaultValue = "1") long current,
                                            @RequestParam(defaultValue = "12") long size) {
        return R.ok(bookService.portalPage(current, size, null, keyword, "update"));
    }

    /** 排行榜：type=all 总榜 / 7d / 30d 聚合日榜，Redis 故障自动降级 DB。 */
    @GetMapping("/rankings")
    // 榜单是高频读接口且分维度取数：按 IP + 归一化后的榜单类型分桶（与榜单 key 同源，
    // 非法值与大小写回落总榜桶而不是各自成桶），防单来源刷榜
    @RateLimit(key = "T(com.readverse.content.service.RankService).rateBucketOf(#type)",
            permits = 100, windowSeconds = 1, dimension = "IP")
    public R<List<RankItemVO>> rankings(@RequestParam(defaultValue = "all") String type,
                                        @RequestParam(defaultValue = "10") int limit) {
        return R.ok(rankService.top(type, limit));
    }

    /** 评分概览：均分 + 人数 + 当前用户自己的评分（未登录 myScore 为 null）。 */
    @GetMapping("/ratings/{bookId}")
    public R<RatingSummaryVO> ratingSummary(@PathVariable Long bookId) {
        return R.ok(ratingService.summary(bookId));
    }

    /** 书评线程分页：顶层分页 + 楼内回复全量（楼中楼），支持可选章节维度过滤。 */
    @GetMapping("/comments")
    public R<PageResult<CommentThreadVO>> comments(@RequestParam Long bookId,
                                                   @RequestParam(required = false) Long chapterId,
                                                   @RequestParam(defaultValue = "1") long current,
                                                   @RequestParam(defaultValue = "10") long size) {
        return R.ok(commentService.pageThreads(bookId, chapterId, current, size));
    }
}
