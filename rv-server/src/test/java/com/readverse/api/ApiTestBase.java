package com.readverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readverse.bootstrap.DataInitializer;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.entity.ContentSensitiveWord;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ContentSensitiveWordMapper;
import com.readverse.framework.security.LoginUser;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.system.entity.SysUser;
import com.readverse.system.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * HTTP 集成测试基类：真实 Spring 上下文 + H2 内存库 + MockMvc。
 *
 * <p>三个约定：
 * <ul>
 *   <li>认证不走 JWT：用 {@code spring-security-test} 的 authentication() 直接注入 LoginUser 主体，
 *       绕开 TokenStore，测试只关心接口行为；</li>
 *   <li>种子数据不执行：DataInitializer 被 mock 掉，避免演示书/评论污染断言；</li>
 *   <li>每个用例前清库：同一上下文共享内存库，必须显式清空，保证用例互不影响。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiTestBase {

    /** 清理顺序无外键约束依赖，按"子表在前"排列便于阅读。 */
    private static final List<String> TABLES = List.of(
            "book_comment", "content_audit_log", "content_sensitive_word",
            "content_chapter", "content_book", "sys_user");

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected SysUserMapper userMapper;
    @Autowired
    protected ContentBookMapper bookMapper;
    @Autowired
    protected ContentChapterMapper chapterMapper;
    @Autowired
    protected ContentSensitiveWordMapper wordMapper;

    /** 阻止演示种子写入测试库。 */
    @MockitoBean
    protected DataInitializer dataInitializer;

    /**
     * 事件发布器打桩：这些用例只验证 HTTP 侧状态与留痕，不验证通知链路。
     * 真实发布会走 @Async 通知消费者，既需要 sys_notify 等额外表，也会让断言与异步写库产生竞态。
     */
    @MockitoBean
    protected EventPublisher eventPublisher;

    @BeforeEach
    void resetDatabase() {
        TABLES.forEach(table -> jdbcTemplate.update("DELETE FROM " + table));
    }

    /** 以指定身份发起请求：roles 走 ROLE_ 前缀，permissions 原样作为 Authority。 */
    protected RequestPostProcessor asUser(Long userId, Set<String> roles, Set<String> permissions) {
        LoginUser user = LoginUser.builder()
                .id(userId)
                .username("user" + userId)
                .nickname("测试用户")
                .roles(roles)
                .permissions(permissions)
                .build();
        return SecurityMockMvcRequestPostProcessors.authentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    /** 管理员身份：ADMIN 角色 + 指定权限点。 */
    protected RequestPostProcessor asAdmin(String... permissions) {
        return asUser(1L, Set.of("ADMIN"), Set.of(permissions));
    }

    protected Long insertUser() {
        SysUser user = new SysUser();
        user.setUsername("reader");
        user.setPassword("{noop}irrelevant");
        user.setNickname("读者甲");
        user.setStatus(1);
        user.setDeleted(0);
        userMapper.insert(user);
        return user.getId();
    }

    protected Long insertBook() {
        ContentBook book = new ContentBook();
        book.setTitle("测试书籍");
        book.setAuthorId(1L);
        book.setCategoryId(1L);
        book.setStatus("ON_SHELF");
        book.setScore(BigDecimal.ZERO);
        book.setRatingCount(0);
        book.setVisitCount(0L);
        book.setWordCount(0);
        book.setChapterCount(0);
        book.setIsVip(false);
        book.setDeleted(0);
        bookMapper.insert(book);
        return book.getId();
    }

    protected Long insertChapter(Long bookId, String status, String content) {
        ContentChapter chapter = new ContentChapter();
        chapter.setBookId(bookId);
        chapter.setChapterNo(1);
        chapter.setTitle("第一章");
        chapter.setWordCount(content.length());
        chapter.setContent(content);
        chapter.setIsVip(false);
        chapter.setStatus(status);
        chapter.setDeleted(0);
        chapterMapper.insert(chapter);
        return chapter.getId();
    }

    protected void insertSensitiveWord(String word) {
        ContentSensitiveWord entity = new ContentSensitiveWord();
        entity.setWord(word);
        entity.setEnabled(1);
        wordMapper.insert(entity);
    }
}
