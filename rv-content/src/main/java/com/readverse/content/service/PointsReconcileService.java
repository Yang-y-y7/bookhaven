package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.service.NotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 每日对账巡检：检出差异并通知管理员（只告警，不自动修正）。
 *
 * <p>拆成独立服务而不是塞进定时任务里，是为了让"执行入口"能脱离 cron 被重复调用
 * （cron 触发属于运行期验证，入口方法本身在测试里可直接执行）。
 *
 * <p>职责边界：自动修正被有意排除——余额与流水不一致属于事实层面的异常，
 * 应该由人看一眼再决定；机器自动改写会把排查线索一起抹掉。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PointsReconcileService {

    /** 对账告警类型：门户铃铛只渲染标题/内容/时间，不依赖该字段做映射。 */
    private static final String NOTIFY_TYPE = "POINTS_RECONCILE";

    private final PointsService pointsService;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final NotifyService notifyService;

    /**
     * 执行一次对账巡检：返回差异清单；有差异时给 ADMIN 全员发站内信。
     *
     * @return 差异清单（空 = 全部一致）
     */
    public List<String> dailyCheck() {
        List<String> diffs = pointsService.reconcile();
        if (diffs.isEmpty()) {
            log.info("Points reconcile check passed: no drift");
            return diffs;
        }
        log.warn("Points reconcile drift detected: {} accounts, details={}", diffs.size(), diffs);
        // 告警失败不影响巡检结论：差异清单已经算出，通知只是投递环节
        try {
            List<Long> receivers = adminReceivers();
            for (Long receiver : receivers) {
                notifyService.create(receiver, NOTIFY_TYPE, "积分对账差异",
                        "检测到 " + diffs.size() + " 个账户的余额与流水不一致，请前往「兑换订单」页执行一键修正。",
                        null);
            }
            log.info("Points reconcile alert sent to {} admins", receivers.size());
        } catch (Exception e) {
            log.error("Points reconcile alert failed, drift={}", diffs, e);
        }
        return diffs;
    }

    /** 查 ADMIN 角色下全部用户（多角色去重，与通知分发器的收件人规则一致）。 */
    private List<Long> adminReceivers() {
        Set<Long> receivers = new LinkedHashSet<>();
        SysRole role = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getCode, "ADMIN")
                .last("limit 1"));
        if (role == null) {
            return new ArrayList<>();
        }
        for (SysUserRole relation : userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                .eq(SysUserRole::getRoleId, role.getId()))) {
            receivers.add(relation.getUserId());
        }
        return new ArrayList<>(receivers);
    }
}
