package com.readverse.api;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 签到月视图与奖励规则的 HTTP 规格（读者视角）。
 *
 * <p>本类跑在 Redis 关闭的默认测试配置下，因此覆盖的是月视图的 **DB 回源路径**
 * （含"Redis 关闭时行为与改造前一致"这条验收）；位图命中与回填是运行期路径，归 09 手工清单，
 * 其可离线验证的部分（位序、越界位）由 {@code SignInBitmapCodecTest} 纯函数测试钉住。
 *
 * <p>日期断言全部相对 {@code LocalDate.now()} 构造，避免月初/月末跑挂。
 */
class SignInCalendarApiTest extends ApiTestBase {

    private static final Set<String> READER_ROLES = Set.of("READER");

    @Test
    void freshReaderSeesEmptyCalendar() throws Exception {
        Long readerId = insertUser();

        monthView(readerId)
                .andExpect(jsonPath("$.data.month").value(YearMonth.now().toString()))
                .andExpect(jsonPath("$.data.signedDays").isEmpty())
                .andExpect(jsonPath("$.data.continuousDays").value(0))
                .andExpect(jsonPath("$.data.signedToday").value(false));
    }

    /** 当月已签天号升序返回，连续天数取当月最后一条记录。 */
    @Test
    void signedDaysAreListedInAscendingOrder() throws Exception {
        Long readerId = insertUser();
        LocalDate today = LocalDate.now();
        insertSignIn(readerId, today.withDayOfMonth(1), 3);
        List<Integer> expected = new ArrayList<>(List.of(1));
        // 2 号及以后才有第二条记录；月初第一天跑测试时只有 1 号一条
        if (today.getDayOfMonth() >= 2) {
            insertSignIn(readerId, today.withDayOfMonth(2), 4);
            expected.add(2);
        }

        monthView(readerId)
                .andExpect(jsonPath("$.data.signedDays").value(expected))
                .andExpect(jsonPath("$.data.continuousDays").value(expected.size() == 2 ? 4 : 3))
                .andExpect(jsonPath("$.data.signedToday").value(expected.contains(today.getDayOfMonth())));
    }

    /** 首次签到：基础奖励 5、连续 1 天，月视图立刻显示今天已签。 */
    @Test
    void freshSignInGivesBaseRewardAndMarksToday() throws Exception {
        Long readerId = insertUser();

        signIn(readerId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reward").value(5))
                .andExpect(jsonPath("$.data.continuousDays").value(1));

        monthView(readerId)
                .andExpect(jsonPath("$.data.signedToday").value(true))
                .andExpect(jsonPath("$.data.signedDays").value(hasItem(LocalDate.now().getDayOfMonth())))
                .andExpect(jsonPath("$.data.continuousDays").value(1));
    }

    /** 连续第 7 天：奖励 5 + 20 = 25，连续天数 7（跨月同样成立，昨日记录按日期直接查）。 */
    @Test
    void seventhDayGivesBonus() throws Exception {
        Long readerId = insertUser();
        insertSignIn(readerId, LocalDate.now().minusDays(1), 6);

        signIn(readerId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reward").value(25))
                .andExpect(jsonPath("$.data.continuousDays").value(7));

        monthView(readerId).andExpect(jsonPath("$.data.continuousDays").value(7));
    }

    /** 连续第 30 天：奖励 5 + 100 = 105。 */
    @Test
    void thirtiethDayGivesBonus() throws Exception {
        Long readerId = insertUser();
        insertSignIn(readerId, LocalDate.now().minusDays(1), 29);

        signIn(readerId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reward").value(105))
                .andExpect(jsonPath("$.data.continuousDays").value(30));
    }

    private ResultActions signIn(Long userId) throws Exception {
        return mockMvc.perform(post("/api/portal/sign-in").with(reader(userId)));
    }

    private ResultActions monthView(Long userId) throws Exception {
        return mockMvc.perform(get("/api/portal/sign-in/month").with(reader(userId)))
                .andExpect(status().isOk());
    }

    private RequestPostProcessor reader(Long userId) {
        return asUser(userId, READER_ROLES, Set.of());
    }
}
