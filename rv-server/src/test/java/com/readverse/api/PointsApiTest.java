package com.readverse.api;

import com.jayway.jsonpath.JsonPath;
import com.readverse.content.entity.PointsExchangeOrder;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 积分兑换的 HTTP 行为规格（读者视角）。
 *
 * <p>断言一律走门户公开接口（账户 / 订单 / 流水 / 商品），不直接查表：
 * 直接查库只能证明 SQL 执行过，证明不了"读者看得到"。
 */
class PointsApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    @Test
    void exchangingGoodsDeductsPriceFromBalance() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        exchange(readerId, goodsId, "key-1").andExpect(status().isOk());

        account(readerId).andExpect(jsonPath("$.data.balance").value(70));
    }

    @Test
    void exchangingWithoutIdempotencyKeyIsRejectedWithoutCharging() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        exchange(readerId, goodsId, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));

        account(readerId).andExpect(jsonPath("$.data.balance").value(100));
    }

    @Test
    void exchangingWithOversizedIdempotencyKeyIsRejected() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        exchange(readerId, goodsId, "k".repeat(65))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));

        account(readerId).andExpect(jsonPath("$.data.balance").value(100));
    }

    /** 同键重放：返回首次订单，不产生第二笔订单、不二次扣分。 */
    @Test
    void replayingSameIdempotencyKeyReturnsOriginalOrderAndChargesOnce() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        String firstOrderNo = orderNoOf(exchange(readerId, goodsId, "key-replay")
                .andExpect(status().isOk()).andReturn());
        String secondOrderNo = orderNoOf(exchange(readerId, goodsId, "key-replay")
                .andExpect(status().isOk()).andReturn());

        assertThat(secondOrderNo).isEqualTo(firstOrderNo);
        orders(readerId).andExpect(jsonPath("$.data.total").value(1));
        account(readerId).andExpect(jsonPath("$.data.balance").value(70));
    }

    /** 虚拟券缺目标：必须拒绝且零副作用，否则就是"扣了积分没拿到权益"。 */
    @Test
    void exchangingTargetGoodsWithoutTargetIdIsRejectedWithoutCharging() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("CHAPTER_UNLOCK", 30, 5);

        exchange(readerId, goodsId, "key-no-target")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));

        // 零副作用：库存、订单、流水、余额都不能动
        goods(readerId).andExpect(jsonPath("$.data[0].stock").value(5));
        orders(readerId).andExpect(jsonPath("$.data.total").value(0));
        logs(readerId).andExpect(jsonPath("$.data.total").value(0));
        account(readerId).andExpect(jsonPath("$.data.balance").value(100));
    }

    /** 对照组：券码类商品不需要解锁目标，不传 targetId 仍应兑换成功。 */
    @Test
    void exchangingCouponWithoutTargetIdStillSucceeds() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        exchange(readerId, goodsId, "key-coupon").andExpect(status().isOk());

        account(readerId).andExpect(jsonPath("$.data.balance").value(70));
    }

    /** 余额不足：业务拒绝，库存与流水零副作用。 */
    @Test
    void exchangingWithoutEnoughPointsFailsWithoutSideEffects() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 10, false);
        Long goodsId = insertGoods("COUPON", 30, 5);

        exchange(readerId, goodsId, "key-poor")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60002));

        goods(readerId).andExpect(jsonPath("$.data[0].stock").value(5));
        orders(readerId).andExpect(jsonPath("$.data.total").value(0));
        logs(readerId).andExpect(jsonPath("$.data.total").value(0));
        account(readerId).andExpect(jsonPath("$.data.balance").value(10));
    }

    /** 售罄：条件更新拦下，不留下订单。 */
    @Test
    void exchangingSoldOutGoodsFailsWithoutCreatingOrder() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 0);

        exchange(readerId, goodsId, "key-soldout")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60004));

        orders(readerId).andExpect(jsonPath("$.data.total").value(0));
        account(readerId).andExpect(jsonPath("$.data.balance").value(100));
    }

    /** 幂等预查命中：他端已用同一 key 完成，直接返回该订单，不重复扣减。 */
    @Test
    void exchangingWithAlreadyCompletedKeyReturnsThatOrderWithoutChargingAgain() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long goodsId = insertGoods("COUPON", 30, 5);
        PointsExchangeOrder preOrder = insertOrder(readerId, goodsId, 30, "key-pre");

        exchange(readerId, goodsId, "key-pre")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(preOrder.getOrderNo()));

        goods(readerId).andExpect(jsonPath("$.data[0].stock").value(5));
        logs(readerId).andExpect(jsonPath("$.data.total").value(0));
        account(readerId).andExpect(jsonPath("$.data.balance").value(100));
    }

    private ResultActions exchange(Long userId, Long goodsId, String key) throws Exception {
        String body = key == null
                ? "{\"goodsId\":%d}".formatted(goodsId)
                : "{\"goodsId\":%d,\"idempotencyKey\":\"%s\"}".formatted(goodsId, key);
        return mockMvc.perform(post("/api/portal/points/exchange")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(reader(userId)));
    }

    private ResultActions account(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/account").with(reader(userId)))
                .andExpect(status().isOk());
    }

    private ResultActions orders(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/orders")
                        .param("current", "1").param("size", "20").with(reader(userId)))
                .andExpect(status().isOk());
    }

    private ResultActions logs(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/logs")
                        .param("current", "1").param("size", "20").with(reader(userId)))
                .andExpect(status().isOk());
    }

    private ResultActions goods(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/points/goods").with(reader(userId)))
                .andExpect(status().isOk());
    }

    private String orderNoOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data.orderNo");
    }

    private RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
