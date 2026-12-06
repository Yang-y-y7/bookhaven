package com.readverse.api;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 热榜在「缓存不可用」时的行为契约（测试 profile 显式关闭 Redis，走降级查询）。
 *
 * <p>钉住降级口径——按累计访问量倒序、只含上架书：这是本次改造必须保真的既有行为。
 * 热榜改读新结构后，测试环境因为「没有重建过」（版本 key 不存在）依然走同一条降级路径，
 * 所以这两条断言在改造前后都必须成立。若改造后它们变了，说明降级口径被改坏了。
 */
class RankingFallbackApiTest extends ApiTestBase {

    @Test
    void totalBoardOrdersByCumulativeClicksWhenCacheIsUnavailable() throws Exception {
        Long low = insertBookWithVisitCount(5L);
        Long high = insertBookWithVisitCount(50L);

        mockMvc.perform(get("/api/portal/rankings").param("type", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].rank").value(1))
                .andExpect(jsonPath("$.data[0].book.id").value(high))
                .andExpect(jsonPath("$.data[0].score").value(50.0))
                .andExpect(jsonPath("$.data[1].rank").value(2))
                .andExpect(jsonPath("$.data[1].book.id").value(low));
    }

    @Test
    void offShelfBookNeverAppearsOnTheBoard() throws Exception {
        Long onShelf = insertBookWithVisitCount(10L);
        Long offShelf = insertBook();
        jdbcTemplate.update("UPDATE content_book SET visit_count = 999, status = 'OFF_SHELF' WHERE id = ?",
                offShelf);

        mockMvc.perform(get("/api/portal/rankings").param("type", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].book.id").value(onShelf));
    }

    /**
     * 窗口榜的分值口径：必须来自按日点击事实的区间求和，而不是累计访问量。
     *
     * <p>构造的关键是让两种口径**可区分**：连读 10 次会让日表与累计访问量同时变成 10，
     * 那时无论走哪条路径断言都是 10，测试毫无区分力（第一版就是这样误判成绿的）。
     * 因此连读之后把累计访问量改成 99——走累计会得到 99、走日表会得到 10。
     */
    @Test
    void windowBoardScoresComeFromDailyClickSums() throws Exception {
        Long bookId = insertBook();
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/portal/books/{id}", bookId))
                    .andExpect(status().isOk());
        }
        jdbcTemplate.update("UPDATE content_book SET visit_count = 99 WHERE id = ?", bookId);

        mockMvc.perform(get("/api/portal/rankings").param("type", "7d"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].rank").value(1))
                .andExpect(jsonPath("$.data[0].book.id").value(bookId))
                .andExpect(jsonPath("$.data[0].score").value(10.0));
    }

    private Long insertBookWithVisitCount(long visitCount) {
        Long bookId = insertBook();
        jdbcTemplate.update("UPDATE content_book SET visit_count = ? WHERE id = ?", visitCount, bookId);
        return bookId;
    }
}
