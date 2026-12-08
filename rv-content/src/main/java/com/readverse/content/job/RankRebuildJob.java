// 内容域定时任务包
package com.readverse.content.job;

import com.readverse.content.service.RankRebuildService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 榜单重建调度：本地兜底，仅在未接入外部调度平台时启用。
 *
 * <p>开关与 CrawlScheduler 同源（{@code rv.scheduler.enabled}），cron 走配置
 * 与 PointsReconcileJob 同范式。启动自愈不在这里——它要随应用启动执行，
 * 不能跟着调度开关一起被关掉。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.scheduler.enabled", havingValue = "true")
public class RankRebuildJob {

    // 榜单重建业务实现
    private final RankRebuildService rebuildService;

    // 默认每 10 分钟执行一次，配置可覆盖
    // 定时重建入口
    @Scheduled(cron = "${rv.rank.rebuild-cron:0 */10 * * * ?}")
    public void rebuild() {
        // 重建全部榜单（内部用锁+版本控制，天然幂等）
        rebuildService.rebuildAll();
    }
}
