package com.readverse.api;

import com.readverse.content.service.SensitiveWordService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 评论机审留痕的 HTTP 行为规格：
 * 命中敏感词被拒绝时，拒绝历史必须落库——拒绝本身是异常路径，但留痕不能随事务回滚消失。
 *
 * <p>为什么断言走 /api/admin/audit-logs 而不是直接查表：审核历史是运营可见的公开能力，
 * 从接口读它才是行为验证；直接查库只能证明 SQL 执行过，证明不了"运营能看到"。
 */
class CommentAuditTrailTest extends ApiTestBase {

    @Autowired
    private SensitiveWordService sensitiveWordService;

    @Test
    void rejectedCommentIsStillRecordedInAuditTrail() throws Exception {
        Long readerId = insertUser();
        Long bookId = insertBook();
        insertSensitiveWord("测试敏感词");
        // 词库由 @PostConstruct 加载，插入后必须重建才能被 scan 看到
        sensitiveWordService.rebuild();

        mockMvc.perform(post("/api/portal/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":%d,\"content\":\"这里有测试敏感词\"}".formatted(bookId))
                        .with(asUser(readerId, Set.of("READER"), Set.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(60006))
                // 文案通用化：不回显命中词，防逐词试撞库（命中词只进审核历史 remark）
                .andExpect(jsonPath("$.message", not(containsString("测试敏感词"))));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("bizType", "COMMENT")
                        .with(asAdmin("content:chapter:review")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records", hasSize(1)))
                .andExpect(jsonPath("$.data.records[0].action").value("REJECTED"))
                .andExpect(jsonPath("$.data.records[0].bizId").value("0"))
                .andExpect(jsonPath("$.data.records[0].remark", containsString("测试敏感词")));
    }
}
