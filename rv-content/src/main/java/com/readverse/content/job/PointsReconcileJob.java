// 内容域定时任务包
package com.readverse.content.job;

import com.readverse.content.service.PointsReconcileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每日积分对账巡检（只检测、只告警，不自动修正）。
 *
 * <p>时间定在 03:10，错开 03:30 的采集全量同步：两件重活不抢同一个窗口。
 * 开关沿用 rv.scheduler.enabled（未接入 XXL-Job 等外部调度平台时的本地兜底）。
 * 差异明细与告警投递在 {@link PointsReconcileService#dailyCheck()} 内完成。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rv.scheduler.enabled", havingValue = "true")
public class PointsReconcileJob {

    // 对账业务实现（检测+告警）
    private final PointsReconcileService reconcileService;

    // cron 可配（rv.points.reconcile-cron），改时间不需要重新发版
    // 默认每天 03:10 执行，配置可覆盖
    // 每日巡检入口
    @Scheduled(cron = "${rv.points.reconcile-cron:0 10 3 * * ?}")
    public void dailyReconcile() {
        try {
            // 执行一次对账检测
            reconcileService.dailyCheck();
        } catch (Exception e) {
            // 单次失败只记日志：不能因为一次对账异常就让后续每天的巡检消失
            log.error("Scheduled points reconcile failed", e);
        }
    }
}
