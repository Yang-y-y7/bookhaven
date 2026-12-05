package com.readverse.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 同账户并发兑换的回归护栏（TICKET 09 运行期缺陷的 CI 侧钉子）。
 *
 * <p>运行期在 MySQL（REPEATABLE READ）上实测过旧实现的两个缺陷：
 * <ol>
 *   <li>「读 version → 条件更新 → 3 次重试」在 RR 下重读拿到的永远是旧 version，
 *       并发一来就抛"账户繁忙"，同账户 100 路兑换 93 路失败；</li>
 *   <li>同幂等键 100 路并发时，多个输家在 {@code FOR UPDATE} 回查 winner 时
 *       持有 S 锁并升级为 X 锁 → InnoDB 死锁回滚 → 500。</li>
 * </ol>
 *
 * <p>本类只钉住第 1 条（余额变更不允许"读-改-写"）：H2 默认 READ_COMMITTED，
 * 旧实现的重试在低并发下仍可能成功，所以这条在本机<b>未必先红</b>——真正的证伪
 * 证据是 {@code scripts/verify-points-concurrency.py} 在 MySQL 上的数字（见 docs/verification.md）。
 * 死锁重试属瞬时错误恢复，H2 无法复现，只做运行期验证。
 *
 * <p>并发度取 16（与连接池 maximum-pool-size 同量级）：MockMvc 共享一个 DispatcherServlet，
 * 过高并发会让测试本身受 H2/线程调度影响而抖动，反而失去护栏价值。
 */
class PointsConcurrentExchangeTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");
    private static final int THREADS = 16;

    @Test
    void concurrentExchangesOnSameAccountAllSucceedWithConsistentLedger() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 1000, true);
        Long goodsId = insertGoods("COUPON", 10, 100);

        List<Integer> statuses = fire(THREADS, index -> mockMvc.perform(post("/api/portal/points/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodsId\":%d,\"idempotencyKey\":\"concurrent-%d\"}".formatted(goodsId, index))
                        .with(asUser(readerId, READER_ROLES, Set.of())))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(200);
        // 断言走门户接口：订单数、余额、流水合计是读者能看到的三个事实，读库只能证明 SQL 跑过
        orders(readerId).andExpect(jsonPath("$.data.total").value(THREADS));
        account(readerId).andExpect(jsonPath("$.data.balance").value(1000 - 10 * THREADS));
        // 流水合计必须回到余额：并发下"变了钱没记账"会立刻在这里暴露
        assertThat(ledgerSum(readerId)).isEqualTo(1000 - 10 * THREADS);
    }

    private ResultActions account(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/account").with(asUser(userId, READER_ROLES, Set.of())))
                .andExpect(status().isOk());
    }

    private ResultActions orders(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/orders")
                        .param("current", "1").param("size", "100")
                        .with(asUser(userId, READER_ROLES, Set.of())))
                .andExpect(status().isOk());
    }

    /** 流水合计：走门户流水接口（一页取满 100 条），与余额对照即可发现"变了钱没记账"。 */
    private int ledgerSum(Long userId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/portal/points/logs")
                        .param("current", "1").param("size", "100")
                        .with(asUser(userId, READER_ROLES, Set.of())))
                .andExpect(status().isOk())
                .andReturn();
        List<Integer> amounts = JsonPath.read(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data.records[*].changeAmount");
        return amounts.stream().mapToInt(Integer::intValue).sum();
    }

    /** 并发发起 n 个请求，返回各自 HTTP 状态；Barrier 式起跑尽量压缩时间差。 */
    private List<Integer> fire(int n, Request task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < n; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.run(index);
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(60, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    /** 可抛受检异常的任务（避免在 lambda 里包 try-catch 噪音）。 */
    @FunctionalInterface
    private interface Request {
        int run(int index) throws Exception;
    }
}
