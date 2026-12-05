package com.readverse.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VIP 付费墙：正文进缓存之后，仍然只对持有权益的读者开放。
 *
 * <p>这里显式开启缓存（L1 Caffeine；测试无 Redis，按设计降级为纯本地，行为与线上 L2 同源）。
 * 缓存 key 是全局的 {@code rv:chapter:{id}}、不含用户维度——所以鉴权只能发生在"取到缓存之后"，
 * 而不是"回源之前"。这两个正是本类要钉住的两条路径。
 *
 * <p>覆盖边界：普通章节"不增加权益查询"是结构性保证（{@code if (isVip)} 才查），
 * 没有可观察的 HTTP 差异，不伪造"查询次数"断言；本类只保证它不会被错误锁住。
 */
@TestPropertySource(properties = "rv.cache.enabled=true")
class VipChapterPaywallTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");
    private static final String VIP_CONTENT = "付费正文不可白读";

    /** P0 回归：有权益读者把正文读进缓存后，无权益读者仍是 60001，且响应里不含正文。 */
    @Test
    void entitledReaderWarmsCacheButOtherReaderStaysLocked() throws Exception {
        Long ownerId = insertUser();
        Long otherId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);
        insertEntitlement(ownerId, "CHAPTER", chapterId, LocalDateTime.now().plusDays(7), 1);

        chapter(ownerId, chapterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(VIP_CONTENT));

        String body = chapter(otherId, chapterId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(VIP_CONTENT);
    }

    /** 未登录访客同样不能从热缓存白读。 */
    @Test
    void anonymousVisitorCannotReadWarmedVipCache() throws Exception {
        Long ownerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);
        insertEntitlement(ownerId, "CHAPTER", chapterId, LocalDateTime.now().plusDays(7), 1);

        chapter(ownerId, chapterId).andExpect(status().isOk());

        mockMvc.perform(get("/api/portal/chapters/" + chapterId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001));
    }

    /** 修复不能误伤：有权益读者第二次读（缓存命中）仍能拿到正文。 */
    @Test
    void entitledReaderStillReadsOnCacheHit() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);
        insertEntitlement(readerId, "CHAPTER", chapterId, LocalDateTime.now().plusDays(7), 1);

        chapter(readerId, chapterId).andExpect(status().isOk());
        chapter(readerId, chapterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(VIP_CONTENT));
    }

    /** 整书权益在缓存命中路径同样生效：买过整本，读缓存里的任一 VIP 章都放行。 */
    @Test
    void bookEntitlementUnlocksWarmedVipCache() throws Exception {
        Long ownerId = insertUser();
        Long buyerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);
        insertEntitlement(ownerId, "CHAPTER", chapterId, LocalDateTime.now().plusDays(7), 1);
        insertEntitlement(buyerId, "BOOK", bookId, LocalDateTime.now().plusDays(7), 1);

        chapter(ownerId, chapterId).andExpect(status().isOk());

        chapter(buyerId, chapterId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(VIP_CONTENT));
    }

    /** 普通章节不受影响：无权益读者连读两次都正常（缓存命中不引入锁）。 */
    @Test
    void nonVipChapterStaysReadableForEveryone() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertChapter(bookId, "PUBLISHED", "公开正文");

        chapter(readerId, chapterId).andExpect(status().isOk());
        chapter(readerId, chapterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("公开正文"));
        mockMvc.perform(get("/api/portal/chapters/" + chapterId)).andExpect(status().isOk());
    }

    /** DB 回源路径（缓存尚未填充）的鉴权保持有效。 */
    @Test
    void coldCacheStillLocksReaderWithoutEntitlement() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);

        chapter(readerId, chapterId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001));
    }

    /**
     * 解锁即时生效：正文已在该读者的热缓存里、他刚兑换完单章权益，下一次读必须直接放行。
     * 这一条钉住"付费墙按当前读者实时校验"，而不是"锁状态被缓存住、要等 TTL 才解锁"。
     */
    @Test
    void unlockingChapterTakesEffectImmediatelyWithWarmCache() throws Exception {
        Long ownerId = insertUser();
        Long readerId = insertUser();
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", VIP_CONTENT);
        Long goodsId = insertGoods("CHAPTER_UNLOCK", 30, 5);
        insertEntitlement(ownerId, "CHAPTER", chapterId, LocalDateTime.now().plusDays(7), 1);
        insertPointsAccount(readerId, 100, false);

        // 正文先进缓存，读者此刻仍被锁
        chapter(ownerId, chapterId).andExpect(status().isOk());
        chapter(readerId, chapterId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60001));

        mockMvc.perform(post("/api/portal/points/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodsId\":%d,\"targetId\":%d,\"idempotencyKey\":\"key-unlock-now\"}"
                                .formatted(goodsId, chapterId))
                        .with(reader(readerId)))
                .andExpect(status().isOk());

        chapter(readerId, chapterId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(VIP_CONTENT));
    }

    private ResultActions chapter(Long userId, Long chapterId) throws Exception {
        return mockMvc.perform(get("/api/portal/chapters/" + chapterId).with(reader(userId)));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
