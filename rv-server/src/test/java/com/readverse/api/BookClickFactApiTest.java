package com.readverse.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 详情页点击事实的 HTTP 侧验收：同日重复浏览落库为「一行」（唯一键生效）。
 *
 * <p><b>为什么断言只读回库（coding-standards 测试 seam 例外条款）</b>：<br>
 * 「只有一行」即唯一键是否生效，经聚合值无法区分——一行 10 次与十行各 1 次求和都是 10，
 * 且唯一键行数没有公开读取接口。累加语义已由 10b 用例经公开接口覆盖：
 * {@code GET /api/portal/rankings?type=7d} 的降级分支直查本表区间求和
 * （见 {@link RankingFallbackApiTest}），本用例不再重复断言计数（SPEC 10a 累加部分退役）。
 *
 * <p><b>这条用例同时是假绿防线</b>：缺表时详情页的 upsert 会抛错并被 {@code catch (Exception)}
 * 吞掉，接口照样 200、其它断言照样通过；只有回库断言会红。改动本用例时不要把它换成
 * 「接口返回 200」这类断言。
 */
class BookClickFactApiTest extends ApiTestBase {

    @Test
    void repeatedDetailViewsAccumulateIntoOneDailyRow() throws Exception {
        Long bookId = insertBook();

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/portal/books/{id}", bookId))
                    .andExpect(status().isOk());
        }

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM stat_book_click_daily WHERE book_id = ?", Integer.class, bookId);

        assertThat(rows).isEqualTo(1);
    }
}
