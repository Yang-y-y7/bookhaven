package com.readverse.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.entity.ReaderEntitlement;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 权益有效期可配置：运营调 rv.points.entitlement-days 不需要改代码重新发版。
 *
 * <p>单独一个测试上下文（覆盖属性 30 天）才能证明"配置真的被读"——默认值 7 与旧硬编码 7 取值相同，
 * 只跑默认上下文的话，把配置项写成常量也照样全绿。
 */
@TestPropertySource(properties = "rv.points.entitlement-days=30")
class PointsEntitlementConfigApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    @Test
    void entitlementDaysComeFromConfiguration() throws Exception {
        Long readerId = insertUser();
        insertPointsAccount(readerId, 100, false);
        Long bookId = insertBook();
        Long chapterId = insertVipChapter(bookId, "PUBLISHED", "付费正文");
        Long goodsId = insertGoods("CHAPTER", 30, 5);

        mockMvc.perform(post("/api/portal/points/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodsId\":%d,\"targetId\":%d,\"idempotencyKey\":\"key-config\"}"
                                .formatted(goodsId, chapterId))
                        .with(asUser(readerId, READER_ROLES, Set.of())))
                .andExpect(status().isOk());

        ReaderEntitlement owned = entitlementMapper.selectOne(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, readerId)
                .eq(ReaderEntitlement::getTargetType, "CHAPTER")
                .eq(ReaderEntitlement::getTargetId, chapterId));
        assertThat(owned).isNotNull();
        long diffSeconds = Math.abs(Duration.between(LocalDateTime.now().plusDays(30),
                owned.getExpireTime()).getSeconds());
        assertThat(diffSeconds).as("配置为 30 天时有效期应为 30 天，实际 %s", owned.getExpireTime())
                .isLessThanOrEqualTo(120);

        mockMvc.perform(get("/api/portal/chapters/" + chapterId)
                        .with(asUser(readerId, READER_ROLES, Set.of())))
                .andExpect(status().isOk());
    }
}
