package com.readverse.content.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 窗口榜的区间起点：7 日含今天共 7 天（今天减 6），30 日含今天共 30 天（今天减 29）。
 *
 * <p>为什么单独测这个：重建取数与降级查询共用同一个起点函数，差一天就会让两条路径
 * 统计不同的天数——而这种偏差在接口上表现为"分数稍微不一样"，很难判断是缓存延迟还是口径错了。
 */
class RankWindowRangeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    @Test
    void sevenDayWindowStartsSixDaysBack() {
        assertThat(RankService.windowStart("7d", TODAY)).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void thirtyDayWindowStartsTwentyNineDaysBack() {
        assertThat(RankService.windowStart("30d", TODAY)).isEqualTo(LocalDate.of(2026, 11, 7));
    }

    @Test
    void totalBoardHasNoWindow() {
        assertThat(RankService.windowStart("all", TODAY)).isNull();
    }
}
