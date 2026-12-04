package com.readverse.crawl.controller;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.crawl.dto.CrawlSourceRequest;
import com.readverse.crawl.entity.CrawlSource;
import com.readverse.crawl.entity.CrawlTask;
import com.readverse.crawl.entity.SysJobLog;
import com.readverse.crawl.service.CrawlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 采集管理接口：书源 CRUD 与连通性测试、手动触发/重放同步任务、作业日志查询（按权限点细控）。
 */
@RestController
@RequestMapping("/api/admin/crawl")
@RequiredArgsConstructor
public class AdminCrawlController {

    private final CrawlService crawlService;

    /** 书源列表：按创建时间倒序。 */
    @GetMapping("/sources")
    @PreAuthorize("hasAuthority('crawl:source:list')")
    public R<List<CrawlSource>> sources() {
        return R.ok(crawlService.sources());
    }

    /** 新建书源：名称唯一校验在 Service。 */
    @PostMapping("/sources")
    @PreAuthorize("hasAuthority('crawl:source:add')")
    public R<CrawlSource> createSource(@Valid @RequestBody CrawlSourceRequest request) {
        return R.ok(crawlService.createSource(request));
    }

    /** 更新书源配置：sourceType/status 未传时保留原值。 */
    @PutMapping("/sources/{id}")
    @PreAuthorize("hasAuthority('crawl:source:edit')")
    public R<CrawlSource> updateSource(@PathVariable Long id, @Valid @RequestBody CrawlSourceRequest request) {
        return R.ok(crawlService.updateSource(id, request));
    }

    /** 删除书源：已产出的书籍/映射不受影响（数据已落内容域）。 */
    @DeleteMapping("/sources/{id}")
    @PreAuthorize("hasAuthority('crawl:source:delete')")
    public R<Void> deleteSource(@PathVariable Long id) {
        crawlService.deleteSource(id);
        return R.ok();
    }

    /** 连通性测试：返回书源可拉取的书籍数量，管理端"测试"按钮。 */
    @PostMapping("/sources/{id}/test")
    @PreAuthorize("hasAuthority('crawl:source:test')")
    public R<Integer> testSource(@PathVariable Long id) {
        return R.ok(crawlService.testSource(id));
    }

    /** 任务分页：可按状态过滤（PENDING/RUNNING/SUCCESS/FAILED）。 */
    @GetMapping("/tasks")
    @PreAuthorize("hasAuthority('crawl:task:list')")
    public R<PageResult<CrawlTask>> tasks(@RequestParam(defaultValue = "1") long current,
                                          @RequestParam(defaultValue = "10") long size,
                                          @RequestParam(required = false) String state) {
        return R.ok(crawlService.tasks(current, size, state));
    }

    /** 手动触发同步：FULL 全量 / CHAPTER 单书章节，停用书源拒绝执行。 */
    @PostMapping("/tasks/trigger")
    // 触发入口与定时任务复用同一 Service 方法，状态机/日志行为一致
    @PreAuthorize("hasAuthority('crawl:task:list')")
    public R<CrawlTask> trigger(@RequestParam Long sourceId,
                                @RequestParam(defaultValue = "FULL") String type) {
        return R.ok(crawlService.trigger(sourceId, type));
    }

    /** 失败任务重放：retryTimes +1，执行中任务禁止重放。 */
    @PostMapping("/tasks/{id}/retry")
    @PreAuthorize("hasAuthority('crawl:task:retry')")
    public R<CrawlTask> retry(@PathVariable Long id) {
        return R.ok(crawlService.retry(id));
    }

    /** 作业日志分页：看板"采集成功率"与执行明细的数据源。 */
    @GetMapping("/job-logs")
    @PreAuthorize("hasAuthority('crawl:task:list')")
    public R<PageResult<SysJobLog>> jobLogs(@RequestParam(defaultValue = "1") long current,
                                            @RequestParam(defaultValue = "10") long size) {
        return R.ok(crawlService.jobLogs(current, size));
    }
}
