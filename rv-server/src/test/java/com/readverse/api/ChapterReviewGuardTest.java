package com.readverse.api;

import com.readverse.content.service.SensitiveWordService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 章节复核守卫的 HTTP 行为规格：PENDING_REVIEW 只能由复核端点放行。
 *
 * <p>编辑是作者/运营动作，不是复核动作。待复核内容被改成"干净"文本后自动上线，
 * 等于用编辑端点绕过了人工复核——这是流水线的信任边界，不是编辑便利性问题。
 */
class ChapterReviewGuardTest extends ApiTestBase {

    @Autowired
    private SensitiveWordService sensitiveWordService;

    @Test
    void editingPendingReviewChapterDoesNotPublishIt() throws Exception {
        Long bookId = insertBook();
        Long chapterId = insertChapter(bookId, "PENDING_REVIEW", "命中敏感词的旧正文");

        editChapter(chapterId, bookId, "改干净后的正文");

        assertStatus(chapterId, "PENDING_REVIEW");
    }

    /** 守卫不能过度：已在架章节的正常编辑仍应保持发布（否则运营改个错别字就下线）。 */
    @Test
    void editingPublishedChapterWithCleanContentKeepsItPublished() throws Exception {
        Long bookId = insertBook();
        Long chapterId = insertChapter(bookId, "PUBLISHED", "原正文");

        editChapter(chapterId, bookId, "修正错别字后的正文");

        assertStatus(chapterId, "PUBLISHED");
    }

    /**
     * 被驳回（DRAFT）的章节修改后仍是草稿：上线必须走 publish 端点。
     * update 只要求 content:chapter:edit，publish 才要求 content:chapter:publish——
     * 编辑自动发布等于让编辑权覆盖发布权。
     */
    @Test
    void editingRejectedChapterStaysDraft() throws Exception {
        Long bookId = insertBook();
        Long chapterId = insertChapter(bookId, "DRAFT", "被驳回的旧正文");

        editChapter(chapterId, bookId, "修改后的正文");

        assertStatus(chapterId, "DRAFT");
    }

    /** 待复核章节再命中敏感词，仍留在待复核，不重复产生发布态。 */
    @Test
    void editingPendingReviewChapterWithSensitiveContentStaysPending() throws Exception {
        Long bookId = insertBook();
        Long chapterId = insertChapter(bookId, "PENDING_REVIEW", "旧正文");
        insertSensitiveWord("测试敏感词");
        sensitiveWordService.rebuild();

        editChapter(chapterId, bookId, "又写了测试敏感词");

        assertStatus(chapterId, "PENDING_REVIEW");
    }

    private void editChapter(Long chapterId, Long bookId, String content) throws Exception {
        mockMvc.perform(put("/api/admin/chapters/" + chapterId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bookId":%d,"chapterNo":1,"title":"第一章","content":"%s"}
                                """.formatted(bookId, content))
                        .with(asAdmin("content:chapter:edit")))
                .andExpect(status().isOk());
    }

    private void assertStatus(Long chapterId, String expected) throws Exception {
        mockMvc.perform(get("/api/admin/chapters/" + chapterId)
                        .with(asAdmin("content:chapter:list")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(expected));
    }
}
