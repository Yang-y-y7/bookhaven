package com.readverse.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TICKET 06：签到 3 次/分钟、兑换 5 次/分钟（USER 维度）。
 *
 * <p>为什么显式打开 {@code rv.rate-limit.enabled}（测试基座默认是关的）：
 * 限流是入口层行为，开关关闭时超限断言会静默漏过，测了等于没测。
 *
 * <p>为什么同时保持 {@code rv.redis.enabled=false}：切面在 Redis 关闭时走
 * {@code RateLimitAspect.tryLocal} 的本地固定窗口，所以"Redis 不可用时本地窗口仍生效"
 * 由本类全部用例天然覆盖（生产 Redis 正常时走 Lua 令牌桶，判定入口是同一个切面）。
 *
 * <p>为什么每例都 {@code insertUser()} 新建用户：窗口计数存在切面内存里、按
 * {@code u:{userId}} 分桶，不随 {@code resetDatabase} 清空；同一用户跨用例复用会让
 * 窗口互相污染，测试顺序一变就假失败。
 */
@TestPropertySource(properties = {"rv.rate-limit.enabled=true", "rv.redis.enabled=false"})
class PointsRateLimitApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    /** 签到业务规则是"每天一次"：前 3 次放行（第 2/3 次被判重复），第 4 次由限流截住。 */
    @Test
    void fourthSignInWithinMinuteIsRejectedByRateLimit() throws Exception {
        Long readerId = insertUser();

        signIn(readerId).andExpect(status().isOk());
        signIn(readerId).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(60003));
        signIn(readerId).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(60003));

        signIn(readerId)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(42901));
    }

    /** 兑换前 5 次真实成交，第 6 次在切面被拒，且不留下订单。 */
    @Test
    void sixthExchangeWithinMinuteIsRejectedByRateLimit() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, true);
        Long goodsId = insertGoods("COUPON", 1, 100);

        for (int i = 1; i <= 5; i++) {
            exchange(readerId, goodsId, "key-rl-" + i).andExpect(status().isOk());
        }

        exchange(readerId, goodsId, "key-rl-6")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(42901));

        // 限流在 Controller 之前拦截：被拒的第 6 次进不了业务事务，订单数停在 5
        mockMvc.perform(get("/api/portal/points/orders")
                        .param("current", "1").param("size", "20").with(reader(readerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(5));
    }

    /** 桶按用户隔离：A 被限流不影响 B；两个接口业务 key 不同，配额也互不占用。 */
    @Test
    void quotaIsIsolatedPerUserAndPerEndpoint() throws Exception {
        Long first = insertUser();
        Long second = insertUser();

        signIn(first);
        signIn(first);
        signIn(first);
        signIn(first).andExpect(status().isTooManyRequests());

        // 另一用户有独立令牌桶
        signIn(second).andExpect(status().isOk());

        // 签到配额耗尽不影响兑换配额（业务 key 前缀不同）。
        // 签到已懒创建积分账户，这里只能充值不能 insert（撞 uk_user）；本用例只关心配额隔离，
        // 不关心流水一致性，因此直接改余额而不补 TEST_SEED 流水。
        jdbcTemplate.update("UPDATE reader_points_account SET balance = 100, total_earned = 100 WHERE user_id = ?", second);
        Long goodsId = insertGoods("COUPON", 1, 10);
        exchange(second, goodsId, "key-iso").andExpect(status().isOk());
    }

    private ResultActions signIn(Long userId) throws Exception {
        return mockMvc.perform(post("/api/portal/sign-in").with(reader(userId)));
    }

    private ResultActions exchange(Long userId, Long goodsId, String key) throws Exception {
        String body = "{\"goodsId\":%d,\"idempotencyKey\":\"%s\"}".formatted(goodsId, key);
        return mockMvc.perform(post("/api/portal/points/exchange")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(reader(userId)));
    }

    private RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
