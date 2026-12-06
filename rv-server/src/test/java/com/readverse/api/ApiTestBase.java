package com.readverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readverse.bootstrap.DataInitializer;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentChapter;
import com.readverse.content.entity.ContentSensitiveWord;
import com.readverse.content.entity.PointsExchangeOrder;
import com.readverse.content.entity.PointsGoods;
import com.readverse.content.entity.ReaderEntitlement;
import com.readverse.content.entity.ReaderPointsAccount;
import com.readverse.content.entity.ReaderPointsLog;
import com.readverse.content.entity.ReaderSignIn;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ContentSensitiveWordMapper;
import com.readverse.content.mapper.PointsExchangeOrderMapper;
import com.readverse.content.mapper.PointsGoodsMapper;
import com.readverse.content.mapper.ReaderEntitlementMapper;
import com.readverse.content.mapper.ReaderPointsAccountMapper;
import com.readverse.content.mapper.ReaderPointsLogMapper;
import com.readverse.content.mapper.ReaderSignInMapper;
import com.readverse.framework.security.LoginUser;
import com.readverse.framework.mq.EventPublisher;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysUser;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysUserMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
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
            "stat_book_click_daily",
            "content_chapter", "content_book", "content_author", "content_category", "sys_user",
            // 积分域 + 通知链路（对账告警验收需要真实写通知）
            "sys_notify", "sys_user_role", "sys_role",
            "reader_entitlement", "points_exchange_order", "points_goods",
            "reader_sign_in", "reader_points_log", "reader_points_account");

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
    @Autowired
    protected PointsGoodsMapper goodsMapper;
    @Autowired
    protected PointsExchangeOrderMapper exchangeOrderMapper;
    @Autowired
    protected ReaderPointsAccountMapper pointsAccountMapper;
    @Autowired
    protected ReaderPointsLogMapper pointsLogMapper;
    @Autowired
    protected ReaderSignInMapper signInMapper;
    @Autowired
    protected ReaderEntitlementMapper entitlementMapper;
    @Autowired
    protected SysRoleMapper roleMapper;
    @Autowired
    protected SysUserRoleMapper userRoleMapper;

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

    /** VIP 章节夹具：付费墙与权益续期用例需要 isVip=true 的已发布章节。 */
    protected Long insertVipChapter(Long bookId, String status, String content) {
        ContentChapter chapter = new ContentChapter();
        chapter.setBookId(bookId);
        chapter.setChapterNo(1);
        chapter.setTitle("付费章");
        chapter.setWordCount(content.length());
        chapter.setContent(content);
        chapter.setIsVip(true);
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

    /** 上架商品：type 决定兑换是否发放权益（含 BOOK/CHAPTER 才发）。 */
    protected Long insertGoods(String type, int price, int stock) {
        PointsGoods goods = new PointsGoods();
        goods.setName("测试商品-" + type);
        goods.setType(type);
        goods.setPointsPrice(price);
        goods.setStock(stock);
        goods.setStatus(1);
        goodsMapper.insert(goods);
        return goods.getId();
    }

    /** 兑换订单夹具：模拟"他端已完成"的历史订单，用于幂等预查/回查场景。 */
    protected PointsExchangeOrder insertOrder(Long userId, Long goodsId, int pointsCost, String idempotencyKey) {
        PointsExchangeOrder order = new PointsExchangeOrder();
        order.setOrderNo("RV-PRE-" + System.nanoTime());
        order.setUserId(userId);
        order.setGoodsId(goodsId);
        order.setPointsCost(pointsCost);
        order.setStatus("SUCCESS");
        order.setCouponCode("RVC-PRE");
        order.setIdempotencyKey(idempotencyKey);
        exchangeOrderMapper.insert(order);
        return order;
    }

    /**
     * 积分账户夹具。{@code ledgerConsistent=true} 时同时写入等额 TEST_SEED 流水，
     * 使"流水求和 == 余额"成立——对账类用例与并发脚本必须用 true，否则预置余额会被当成差异。
     */
    protected void insertPointsAccount(Long userId, int balance, boolean ledgerConsistent) {
        ReaderPointsAccount account = new ReaderPointsAccount();
        account.setUserId(userId);
        account.setBalance(balance);
        account.setTotalEarned(ledgerConsistent ? balance : 0);
        account.setTotalSpent(0);
        account.setVersion(0);
        pointsAccountMapper.insert(account);
        if (ledgerConsistent) {
            insertPointsLog(userId, balance, "TEST_SEED", "测试预置");
        }
    }

    /** 积分流水夹具（bizId 为空，TEST_SEED 不参与业务幂等）。 */
    protected void insertPointsLog(Long userId, int changeAmount, String bizType, String remark) {
        ReaderPointsLog log = new ReaderPointsLog();
        log.setUserId(userId);
        log.setChangeAmount(changeAmount);
        log.setBalanceAfter(changeAmount);
        log.setBizType(bizType);
        log.setRemark(remark);
        pointsLogMapper.insert(log);
    }

    /** 签到记录夹具：指定日期与当时的连续天数。 */
    protected void insertSignIn(Long userId, LocalDate date, int continuousDays) {
        ReaderSignIn signIn = new ReaderSignIn();
        signIn.setUserId(userId);
        signIn.setSignDate(date);
        signIn.setContinuousDays(continuousDays);
        signIn.setRewardPoints(5);
        signInMapper.insert(signIn);
    }

    /** 阅读权益夹具：expireTime 可为 null（永久），status 1=有效。 */
    protected Long insertEntitlement(Long userId, String targetType, Long targetId,
                                     LocalDateTime expireTime, int status) {
        ReaderEntitlement entitlement = new ReaderEntitlement();
        entitlement.setUserId(userId);
        entitlement.setTargetType(targetType);
        entitlement.setTargetId(targetId);
        entitlement.setSource("EXCHANGE");
        entitlement.setExpireTime(expireTime);
        entitlement.setStatus(status);
        entitlementMapper.insert(entitlement);
        return entitlement.getId();
    }

    /** 角色夹具（按 code 唯一）。 */
    protected Long insertRole(String code) {
        SysRole role = new SysRole();
        role.setCode(code);
        role.setName(code);
        role.setStatus(1);
        role.setSort(0);
        roleMapper.insert(role);
        return role.getId();
    }

    /** 用户-角色绑定夹具。 */
    protected void bindRole(Long userId, Long roleId) {
        SysUserRole relation = new SysUserRole();
        relation.setUserId(userId);
        relation.setRoleId(roleId);
        userRoleMapper.insert(relation);
    }
}
