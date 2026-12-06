package com.readverse.content.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 榜单类型归一化与 key 派生契约。
 *
 * <p>为什么这条要用纯函数测而不是打接口：两把 key（榜单 key 与版本 key）是否由**同一个**归一化
 * 结果派生，在 HTTP 层完全观察不到——拼错了数据仍然正确、接口仍然 200、日志一行不打，只是缓存
 * 静默失效（大小写请求永久走库）。这是唯一能自动化覆盖它的地方。
 */
class RankKeyNormalizationTest {

    @Test
    void lowercaseAndUppercaseTypesNormalizeToTheSameBoard() {
        assertThat(RankService.normalize("ALL")).isEqualTo("all");
        assertThat(RankService.normalize("7D")).isEqualTo("7d");
        assertThat(RankService.normalize("30D")).isEqualTo("30d");
    }

    @Test
    void unknownOrMissingTypeFallsBackToTotalBoard() {
        assertThat(RankService.normalize("10d")).isEqualTo("all");
        assertThat(RankService.normalize("")).isEqualTo("all");
        assertThat(RankService.normalize(null)).isEqualTo("all");
    }

    @Test
    void boardKeyAndRevisionKeyDeriveFromTheSameNormalizedType() {
        String normalized = RankService.normalize("ALL");

        assertThat(RankService.rankKeyOf(normalized)).isEqualTo("rv:rank:book:all");
        assertThat(RankService.revKeyOf(normalized)).isEqualTo("rv:rank:book:rev:all");
    }

    @Test
    void windowBoardsKeepTheirOwnKeys() {
        assertThat(RankService.rankKeyOf("7d")).isEqualTo("rv:rank:book:7d");
        assertThat(RankService.revKeyOf("7d")).isEqualTo("rv:rank:book:rev:7d");
        assertThat(RankService.rankKeyOf("30d")).isEqualTo("rv:rank:book:30d");
    }

    @Test
    void rateLimitBucketDerivesFromTheSameNormalizedType() {
        // 限流分桶与榜单口径同源：变体输入（大小写、前后空白、非法值）不各自成桶
        assertThat(RankService.rateBucketOf("ALL")).isEqualTo("rank:all");
        assertThat(RankService.rateBucketOf(" 7D ")).isEqualTo("rank:7d");
        assertThat(RankService.rateBucketOf("bogus")).isEqualTo("rank:all");
        assertThat(RankService.rateBucketOf(null)).isEqualTo("rank:all");
    }
}
