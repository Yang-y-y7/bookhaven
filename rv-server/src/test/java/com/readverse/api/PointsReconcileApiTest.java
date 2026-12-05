package com.readverse.api;

import com.jayway.jsonpath.JsonPath;
import com.readverse.content.service.PointsReconcileService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 积分对账：检出差异 → 一键修正 → 再对账为空；差异存在时每日任务要通知到管理员。
 *
 * <p>断言一律走管理端/门户接口：对账结果、余额、修正流水、站内信都是调用方能看到的东西。
 * 唯一被"直接调用"的是每日任务的执行入口 {@link PointsReconcileService#dailyCheck()}——
 * cron 本身属于运行期验证，入口方法才是可重复执行的部分。
 */
class PointsReconcileApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    @Autowired
    private PointsReconcileService reconcileService;

    /** 篡改余额（有余额无流水）后，对账能列出「用户 / 余额 / 流水和」三元组。 */
    @Test
    void reconcileListsDriftWithUserBalanceAndLedger() throws Exception {
        Long readerId = tamperBalance(100, 95);

        String body = reconcile().andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<String> diffs = JsonPath.read(body, "$.data");
        assertThat(diffs).anySatisfy(d -> assertThat(d)
                .contains("user=" + readerId)
                .contains("balance=100")
                .contains("ledger=95"));
    }

    /** 一键修正：余额回到流水和，留下 RECONCILE_FIX 流水，再对账为空。 */
    @Test
    void fixingDriftRestoresBalanceAndRecordsAdjustment() throws Exception {
        Long readerId = tamperBalance(100, 95);

        fix().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checked").value(1))
                .andExpect(jsonPath("$.data.fixed").value(1));

        account(readerId).andExpect(jsonPath("$.data.balance").value(95));

        String logs = logs(readerId).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> fixes = JsonPath.read(logs, "$.data.records[?(@.bizType=='RECONCILE_FIX')]");
        assertThat(fixes).hasSize(1);
        // 修正流水金额为 0：余额只是被拉回事实，没有发生新的积分流动（金额非 0 会让不变式再次破裂）
        assertThat(fixes.get(0).get("changeAmount")).isEqualTo(0);
        assertThat(fixes.get(0).get("balanceAfter")).isEqualTo(95);

        String after = reconcile().andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> diffs = JsonPath.read(after, "$.data");
        assertThat(diffs).isEmpty();
    }

    /** 连修两次：第二次无可修项（RECONCILE_FIX 的 biz_id 为空不去重，重复修正也不会 500）。 */
    @Test
    void fixingTwiceIsANoOp() throws Exception {
        tamperBalance(100, 95);

        fix().andExpect(jsonPath("$.data.fixed").value(1));
        fix().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checked").value(0))
                .andExpect(jsonPath("$.data.fixed").value(0));
    }

    /** 有差异时每日任务通知 ADMIN 全员（站内信 type = POINTS_RECONCILE）。 */
    @Test
    void dailyCheckNotifiesAdminsWhenDriftExists() throws Exception {
        tamperBalance(100, 95);
        Long adminId = insertUser();
        bindRole(adminId, insertRole("ADMIN"));

        List<String> diffs = reconcileService.dailyCheck();

        assertThat(diffs).hasSize(1);
        String body = notifications(adminId).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> alerts = JsonPath.read(body, "$.data.records[?(@.type=='POINTS_RECONCILE')]");
        assertThat(alerts).hasSize(1);
        assertThat(String.valueOf(alerts.get(0).get("content"))).contains("1");
    }

    /** 无差异时不打扰管理员：对账告警不能变成每日噪音。 */
    @Test
    void dailyCheckStaysSilentWhenBalanced() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, true);
        Long adminId = insertUser();
        bindRole(adminId, insertRole("ADMIN"));

        assertThat(reconcileService.dailyCheck()).isEmpty();

        notifications(adminId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    /** 修正端点复用 points:order:list，普通读者调用被拒。 */
    @Test
    void fixRequiresPointsOrderPermission() throws Exception {
        Long readerId = insertUser();
        mockMvc.perform(post("/api/admin/points/reconcile/fix").with(asUser(readerId, READER_ROLES, Set.of())))
                .andExpect(status().isForbidden());
    }

    /** 造差异：账户余额 100，但流水只记了 95——典型的人工改库/半截事务残留。 */
    private Long tamperBalance(int balance, int ledger) {
        Long userId = insertUser();
        insertPointsAccount(userId, balance, false);
        insertPointsLog(userId, ledger, "TEST_SEED", "预置流水");
        return userId;
    }

    private ResultActions reconcile() throws Exception {
        return mockMvc.perform(post("/api/admin/points/reconcile")
                .with(asAdmin("points:order:list")));
    }

    private ResultActions fix() throws Exception {
        return mockMvc.perform(post("/api/admin/points/reconcile/fix")
                .with(asAdmin("points:order:list")));
    }

    private ResultActions account(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/account")
                .with(asUser(userId, READER_ROLES, Set.of())));
    }

    private ResultActions logs(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/logs")
                .param("current", "1").param("size", "20")
                .with(asUser(userId, READER_ROLES, Set.of())));
    }

    private ResultActions notifications(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/notifications")
                .param("current", "1").param("size", "20")
                .with(asUser(userId, READER_ROLES, Set.of())));
    }
}
