package com.readverse.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.entity.ReaderEntitlement;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 权益发放与续期的 HTTP 行为规格：读者花的积分必须换来（更长的）可读时间。
 *
 * <p>断言分两半，缺一不可：
 * <ul>
 *   <li><b>行为半</b>：章节能不能读走门户章节接口（60001 = 锁着），这是读者能感知的唯一结果；</li>
 *   <li><b>事实半</b>：过期时间与行数没有对读者暴露的读取接口，只能回库核对。
 *       "续期基准"（从旧过期时间叠加，而不是从今天重新算）无法通过"现在能不能读"区分——
 *       两种实现当下都可读，差的 23 天要等 30 天才暴露。这一半必须读库。</li>
 * </ul>
 */
class PointsEntitlementApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");
    /** 默认配置 rv.points.entitlement-days = 7，未在测试里覆盖。 */
    private static final int ENTITLEMENT_DAYS = 7;

    /** 9a：现有权益未过期，复购应在原过期时间上叠加，早买不缩短。 */
    @Test
    void rebuyingUnexpiredChapterUnlockExtendsFromExistingExpiry() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        Long goodsId = insertGoods("CHAPTER", 30, 5);
        LocalDateTime oldExpire = LocalDateTime.now().plusDays(30);
        insertEntitlement(readerId, "CHAPTER", chapterId, oldExpire, 1);

        exchange(readerId, goodsId, "key-extend", chapterId).andExpect(status().isOk());

        ReaderEntitlement owned = entitlement(readerId, "CHAPTER", chapterId);
        assertWithinTwoMinutes(owned.getExpireTime(), oldExpire.plusDays(ENTITLEMENT_DAYS));
        assertThat(owned.getStatus()).isEqualTo(1);
        assertThat(entitlementRows(readerId, "CHAPTER", chapterId)).isEqualTo(1);
        account(readerId).andExpect(jsonPath("$.data.balance").value(70));
        orders(readerId).andExpect(jsonPath("$.data.total").value(1));
    }

    /** 9b：权益已过期，复购应从"现在"起算（而不是从早已过去的过期时间起算）。 */
    @Test
    void rebuyingExpiredChapterUnlockRestartsFromNow() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        Long goodsId = insertGoods("CHAPTER", 30, 5);
        insertEntitlement(readerId, "CHAPTER", chapterId, LocalDateTime.now().minusDays(2), 1);

        exchange(readerId, goodsId, "key-expired", chapterId).andExpect(status().isOk());

        ReaderEntitlement owned = entitlement(readerId, "CHAPTER", chapterId);
        assertWithinTwoMinutes(owned.getExpireTime(), LocalDateTime.now().plusDays(ENTITLEMENT_DAYS));
        assertThat(owned.getStatus()).isEqualTo(1);
        assertThat(entitlementRows(readerId, "CHAPTER", chapterId)).isEqualTo(1);
        account(readerId).andExpect(jsonPath("$.data.balance").value(70));
        orders(readerId).andExpect(jsonPath("$.data.total").value(1));
    }

    /** 曾被管理员停用的权益，读者付费后恢复可用：付费优先于治理停用状态。 */
    @Test
    void rebuyingDisabledEntitlementReactivatesIt() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        Long goodsId = insertGoods("CHAPTER", 30, 5);
        LocalDateTime oldExpire = LocalDateTime.now().plusDays(3);
        insertEntitlement(readerId, "CHAPTER", chapterId, oldExpire, 0);

        exchange(readerId, goodsId, "key-reactivate", chapterId).andExpect(status().isOk());

        ReaderEntitlement owned = entitlement(readerId, "CHAPTER", chapterId);
        assertThat(owned.getStatus()).isEqualTo(1);
        assertWithinTwoMinutes(owned.getExpireTime(), oldExpire.plusDays(ENTITLEMENT_DAYS));
        assertThat(entitlementRows(readerId, "CHAPTER", chapterId)).isEqualTo(1);
    }

    /** 整书畅读：兑换 BOOK 类商品后，该书全部 VIP 章节可读。 */
    @Test
    void buyingWholeBookPassUnlocksVipChapter() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        Long goodsId = insertGoods("BOOK", 50, 5);

        chapter(readerId, chapterId).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001));
        exchange(readerId, goodsId, "key-book", bookId).andExpect(status().isOk());

        chapter(readerId, chapterId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("付费正文"));
        account(readerId).andExpect(jsonPath("$.data.balance").value(50));
    }

    /** 权益过期后章节重新锁定：访问权跟随购买周期，不会"买一次永久白读"。 */
    @Test
    void expiredEntitlementLocksChapterAgain() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        insertEntitlement(readerId, "CHAPTER", chapterId, LocalDateTime.now().minusMinutes(1), 1);

        chapter(readerId, chapterId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001));
    }

    /** 未过期权益照常可读——上一条用例的对照组，避免"一律拒绝"也能绿。 */
    @Test
    void unexpiredEntitlementStillReadsChapter() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        insertEntitlement(readerId, "CHAPTER", chapterId, LocalDateTime.now().plusMinutes(30), 1);

        chapter(readerId, chapterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("付费正文"));
    }

    private void assertWithinTwoMinutes(LocalDateTime actual, LocalDateTime expected) {
        long diffSeconds = Math.abs(Duration.between(expected, actual).getSeconds());
        assertThat(diffSeconds).as("过期时间应≈%s，实际 %s", expected, actual)
                .isLessThanOrEqualTo(120);
    }

    private ReaderEntitlement entitlement(Long userId, String targetType, Long targetId) {
        return entitlementMapper.selectOne(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, targetType)
                .eq(ReaderEntitlement::getTargetId, targetId));
    }

    private Long entitlementRows(Long userId, String targetType, Long targetId) {
        return entitlementMapper.selectCount(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, targetType)
                .eq(ReaderEntitlement::getTargetId, targetId));
    }

    private ResultActions exchange(Long userId, Long goodsId, String key, Long targetId) throws Exception {
        String body = "{\"goodsId\":%d,\"targetId\":%d,\"idempotencyKey\":\"%s\"}"
                .formatted(goodsId, targetId, key);
        return mockMvc.perform(post("/api/portal/points/exchange")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(reader(userId)));
    }

    private ResultActions chapter(Long userId, Long chapterId) throws Exception {
        return mockMvc.perform(get("/api/portal/chapters/" + chapterId).with(reader(userId)));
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

    private org.springframework.test.web.servlet.request.RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
