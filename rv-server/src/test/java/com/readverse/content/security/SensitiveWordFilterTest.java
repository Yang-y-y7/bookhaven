package com.readverse.content.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveWordFilterTest {

    @Test
    void returnsHitWordWhenTextContainsSensitiveWord() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("敏感词"));
        List<String> hits = filter.match("这段文字包含敏感词请注意");

        assertThat(hits).containsExactly("敏感词");
    }

    @Test
    void prefersLongestMatchWhenShorterWordEndsMidwayOfLongerOne() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("诈骗", "诈骗活动"));
        List<String> hits = filter.match("警惕诈骗活动");

        assertThat(hits).containsExactly("诈骗活动");
    }

    @Test
    void reportsRepeatedHitWordOnlyOnce() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("敏感词"));
        List<String> hits = filter.match("敏感词一敏感词二");

        assertThat(hits).containsExactly("敏感词");
    }

    @Test
    void matchesIgnoreCaseAndFullWidthVariants() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("beijing"));
        assertThat(filter.match("welcome to beijing")).containsExactly("beijing");
        assertThat(filter.match("welcome to ＢＥＩＪＩＮＧ")).containsExactly("beijing");
        assertThat(filter.match("ＢＥＩＪＩＮＧ")).containsExactly("beijing");
    }

    @Test
    void skipsWhitelistedSeparatorsInsideWord() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("敏感词"));
        assertThat(filter.match("敏.感.词")).containsExactly("敏感词");
        assertThat(filter.match("敏·感*词")).containsExactly("敏感词");
        assertThat(filter.match("敏 感 词")).containsExactly("敏感词");
        assertThat(filter.match("敏-感-词")).containsExactly("敏感词");
    }

    @Test
    void doesNotSkipNonWhitelistedSeparators() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("敏感词"));
        assertThat(filter.match("敏，感词")).isEmpty();
    }

    @Test
    void passesEverythingWhenWordBankIsEmptyOrBlank() {
        assertThat(new SensitiveWordFilter(List.of()).match("任意内容敏感词")).isEmpty();
        assertThat(new SensitiveWordFilter(List.of("", "敏感词")).match("包含敏感词")).containsExactly("敏感词");
    }

    @Test
    void toleratesNullAndBlankText() {
        SensitiveWordFilter filter = new SensitiveWordFilter(List.of("敏感词"));
        assertThat(filter.match(null)).isEmpty();
        assertThat(filter.match("")).isEmpty();
    }
}
