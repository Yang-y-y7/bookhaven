package com.readverse.crawl.controller;

import com.readverse.common.result.R;
import com.readverse.content.service.StatsService;
import com.readverse.content.vo.DashboardSummaryVO;
import com.readverse.content.vo.TrendPointVO;
import com.readverse.crawl.service.CrawlService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 运营看板接口：汇总指标（含采集成功率/未完成任务数）与书籍、阅读趋势图数据。
 */
@RestController
@RequestMapping("/api/admin/dashboard")
@RequiredArgsConstructor
public class AdminDashboardController {

    private final StatsService statsService;
    private final CrawlService crawlService;

    /** 看板汇总：内容域四项基础指标 + 采集域两项（未完成任务数/成功率）拼合。 */
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('stats:view')")
    public R<DashboardSummaryVO> summary() {
        // 基础指标来自内容域 StatsService，采集指标来自本模块 CrawlService
        DashboardSummaryVO base = statsService.summary();
        // 跨模块拼合 VO：字段顺序 books/chapters/users/todayReads/pending/successRate
        return R.ok(new DashboardSummaryVO(base.books(), base.chapters(), base.users(), base.todayReads(),
                crawlService.pendingCount(), crawlService.successRate()));
    }

    /** 书籍增长趋势：近 N 天每日新增书籍数，缺数据天补零。 */
    @GetMapping("/book-trend")
    @PreAuthorize("hasAuthority('stats:view')")
    public R<List<TrendPointVO>> bookTrend(@RequestParam(defaultValue = "7") int days) {
        return R.ok(statsService.bookTrend(days));
    }

    /** 阅读活跃趋势：近 N 天每日阅读记录更新数，缺数据天补零。 */
    @GetMapping("/read-activity")
    @PreAuthorize("hasAuthority('stats:view')")
    public R<List<TrendPointVO>> readActivity(@RequestParam(defaultValue = "7") int days) {
        return R.ok(statsService.readActivity(days));
    }
}
