package com.readverse.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Set;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单号生成的 HTTP 侧验收（Redis 关闭路径）。
 *
 * <p>测试基座默认 {@code rv.redis.enabled=false}，因此这里覆盖的是"序列不可用时兑换仍然成功、
 * 且订单号回退到历史格式"这条验收。日序列格式与键名由 {@code OrderNoFactoryTest} 桩测覆盖，
 * 真实 Redis 的 INCR/EXPIRE 行为归 09 运行期验证。
 *
 * <p>为什么不在这里断言"日期前缀"：CI 走的是回退分支，断言日期前缀等于断言错误分支。
 */
class OrderNoApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    @Test
    void exchangeSucceedsWithoutRedisAndFallsBackToLegacyOrderNo() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, true);
        Long goodsId = insertGoods("COUPON", 1, 10);

        String body = "{\"goodsId\":%d,\"idempotencyKey\":\"key-order-no\"}".formatted(goodsId);
        mockMvc.perform(post("/api/portal/points/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(reader(readerId)))
                .andExpect(status().isOk())
                // 回退口径：RV + 13 位毫秒 + 4 位随机
                .andExpect(jsonPath("$.data.orderNo").value(matchesPattern("^RV\\d{17}$")))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"));
    }

    private RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
