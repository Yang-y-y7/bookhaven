package com.readverse.crawl.job;

import com.readverse.crawl.entity.CrawlSource;
import com.readverse.crawl.service.CrawlService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
// 开关默认关闭：仅在未接入 XXL-Job 等外部调度平台时作为本地兜底启用
@ConditionalOnProperty(name = "rv.scheduler.enabled", havingValue = "true")
public class CrawlScheduler {

    private final CrawlService crawlService;

    /**
     * Local fallback for XXL-Job fullSyncJob. Disabled by default; enable with rv.scheduler.enabled=true.
     */
    @Scheduled(cron = "0 30 3 * * ?")
    /** 遍历全部启用书源逐个触发全量同步，单源失败不影响其他源。 */
    public void dailyFullSync() {
        for (CrawlSource source : crawlService.sources()) {
            // 只同步启用中的书源，停用源跳过
            if (source.getStatus() != null && source.getStatus() == 1) {
                try {
                    // 复用与手动触发相同的 trigger 入口，状态机/日志逻辑保持一致
                    crawlService.trigger(source.getId(), "FULL");
                    log.info("Scheduled full sync finished for source {}", source.getName());
                } catch (Exception e) {
                    // 单个书源失败仅记日志并继续，保证整批调度不被拖垮
                    log.error("Scheduled full sync failed for source {}", source.getName(), e);
                }
            }
        }
    }
}
