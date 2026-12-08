// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.dto.ExchangeRequest;
import com.readverse.content.entity.PointsExchangeOrder;
import com.readverse.content.entity.PointsGoods;
import com.readverse.content.entity.ReaderEntitlement;
import com.readverse.content.entity.ReaderPointsAccount;
import com.readverse.content.entity.ReaderPointsLog;
import com.readverse.content.entity.ReaderSignIn;
import com.readverse.content.mapper.PointsExchangeOrderMapper;
import com.readverse.content.mapper.PointsGoodsMapper;
import com.readverse.content.mapper.ReaderEntitlementMapper;
import com.readverse.content.mapper.ReaderPointsAccountMapper;
import com.readverse.content.mapper.ReaderPointsLogMapper;
import com.readverse.content.mapper.ReaderSignInMapper;
import com.readverse.content.vo.ExchangeResultVO;
import com.readverse.content.vo.PointsAccountVO;
import com.readverse.content.vo.ReconcileDiffVO;
import com.readverse.content.vo.ReconcileFixResultVO;
import com.readverse.content.vo.SignInMonthVO;
import com.readverse.content.vo.SignInResultVO;
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 积分域服务：签到、积分账户、商品兑换、对账。
 *
 * <p>一致性设计（本模块的面试重点）：
 * <ul>
 *   <li><b>流水即事实</b>：reader_points_log 是积分变动的唯一事实来源，
 *       账户余额只是投影，两者通过对账接口（{@link #reconcile()}）核验；</li>
 *   <li><b>防超扣</b>：变更走单条条件更新——UPDATE 在 SQL 侧自增/自减并带
 *       {@code balance >= 扣减额} 条件，更新行数为 0 即余额不足（无"读-改-写"，无重试死循环）；</li>
 *   <li><b>防重签到</b>：reader_sign_in 表 (user_id, sign_date) 唯一键兜底，
 *       先查后插仍撞唯一键时（并发双击）捕获异常转为"已签到"业务异常；
 *       Redis Bitmap 仅作月视图展示加速，不是防重依据；</li>
 *   <li><b>兑换幂等</b>：幂等键必填；订单插入作为并发 claim 先于一切副作用，
 *       撞键时当前读回查并发 winner 并返回其订单；库存扣减用 stock > 0
 *       条件更新原子防超卖；同一事务内"订单 → 库存 → 积分 → 权益"任一失败整体回滚。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PointsService {

    // 紧凑日期格式（签到 bizId）
    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    /** 兑换最大尝试次数：仅对瞬时锁冲突（死锁/锁等待超时）重试，业务异常不重试。 */
    private static final int EXCHANGE_MAX_ATTEMPTS = 3;

    // 积分账户表读写
    private final ReaderPointsAccountMapper accountMapper;
    // 积分流水表读写
    private final ReaderPointsLogMapper logMapper;
    // 签到表读写
    private final ReaderSignInMapper signInMapper;
    // 商品表读写
    private final PointsGoodsMapper goodsMapper;
    // 兑换订单表读写
    private final PointsExchangeOrderMapper orderMapper;
    // 权益表读写
    private final ReaderEntitlementMapper entitlementMapper;
    // 订单号生成器
    private final OrderNoFactory orderNoFactory;
    // Redis 模板（签到位图）
    private final StringRedisTemplate redis;
    /** 编程式事务：兑换需要对"撞死锁"整事务重跑（新事务 = 新快照），注解式无法在方法内重入。 */
    private final TransactionTemplate transactionTemplate;

    // 读取签到基础积分
    @Value("${rv.points.sign-in-base:5}")
    // 每日签到基础奖励
    private int signInBase;
    // 读取连续 7 天奖励
    @Value("${rv.points.continuous-seven-bonus:20}")
    // 连续 7 天额外奖励
    private int sevenBonus;
    // 读取连续 30 天奖励
    @Value("${rv.points.continuous-thirty-bonus:100}")
    // 连续 30 天额外奖励
    private int thirtyBonus;
    /** 权益有效期（天）：兑换单章/整书权益时发放的时长，复购同目标按此值续期叠加。 */
    @Value("${rv.points.entitlement-days:7}")
    // 权益发放天数
    private int entitlementDays;
    // 读取 Redis 总开关
    @Value("${rv.redis.enabled:true}")
    // 关闭时跳过位图读写
    private boolean redisEnabled;

    /** 查询当前用户积分账户概览（余额 / 累计获得 / 累计消费），账户不存在则懒创建。 */
    public PointsAccountVO account() {
        // 强制要求登录，未登录直接抛异常
        Long userId = SecurityUtils.requireUserId();
        // 懒创建账户：不存在则首次访问自动建 0 余额账户
        ReaderPointsAccount account = getOrCreateAccount(userId);
        // 只返回账户三个投影字段给前端，不外露内部结构
        return new PointsAccountVO(account.getBalance(), account.getTotalEarned(), account.getTotalSpent());
    }

    /**
     * 每日签到：连续签到 7/30 天叠加额外奖励。
     * 防重三道防线：先查重 → 唯一键兜底（DataIntegrityViolationException 转业务异常）→
     * 积分入账走乐观锁条件更新。
     *
     * @throws BizException 当日已签到（SIGN_IN_DUPLICATED）
     */
    @Transactional
    public SignInResultVO signIn() {
        // 强制要求登录，取当前用户标识
        Long userId = SecurityUtils.requireUserId();
        // 取当前日期，作为本次签到的日期基准
        LocalDate today = LocalDate.now();
        // 第一道防线：显式查重，正常路径给出友好提示
        Long exists = signInMapper.selectCount(Wrappers.<ReaderSignIn>lambdaQuery()
                .eq(ReaderSignIn::getUserId, userId)
                .eq(ReaderSignIn::getSignDate, today));
        // 已查到了今天的签到记录，直接判定重复签到
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.SIGN_IN_DUPLICATED);
        }
        // 查昨日签到记录以计算连续天数
        ReaderSignIn yesterday = signInMapper.selectOne(Wrappers.<ReaderSignIn>lambdaQuery()
                .eq(ReaderSignIn::getUserId, userId)
                .eq(ReaderSignIn::getSignDate, today.minusDays(1)));
        // 昨日有签到则连续数 +1，否则重新计为 1
        int continuous = yesterday == null ? 1 : yesterday.getContinuousDays() + 1;
        // 奖励先从签到基础值起步
        int reward = signInBase;
        // 连续签满 7 天叠加第七天奖励
        if (continuous == 7) {
            reward += sevenBonus;
        }
        // 连续签满 30 天叠加三十天奖励
        if (continuous == 30) {
            reward += thirtyBonus;
        }
        // 组装签到记录实体
        ReaderSignIn signIn = new ReaderSignIn();
        signIn.setUserId(userId);
        signIn.setSignDate(today);
        signIn.setContinuousDays(continuous);
        signIn.setRewardPoints(reward);
        try {
            // 落签到记录；并发双击撞唯一键时在下方 catch 转为业务异常
            signInMapper.insert(signIn);
            // 第二道防线：积分入账走条件更新（余额不足等异常继续上抛）
            int balance = changePoints(userId, reward, "SIGN_IN",
                    Long.valueOf(today.format(BASIC_DATE)), "每日签到");
            // Bitmap 只做展示加速，写入失败不影响签到结果
            markBitmap(userId, today);
            // 返回本次签到结果：成功 + 奖励 + 连续天数 + 变动后余额
            return new SignInResultVO(true, reward, continuous, balance);
        } catch (DataIntegrityViolationException e) {
            // 并发场景唯一键冲突，统一对外表现为"已签到"
            throw new BizException(ErrorCode.SIGN_IN_DUPLICATED);
        }
    }

    /**
     * 积分变更核心方法：单条 SQL 原子完成"余额 + 累计收支 + version"变更。
     *
     * <p><b>为什么不用「读 version → 条件更新 → 冲突重试」</b>（TICKET 09 运行期实证）：
     * MySQL 默认 REPEATABLE READ，事务内普通 SELECT 读的是本事务首个查询建立的快照。
     * 冲突后重试再读，拿到的<b>仍是旧 version</b>，3 次重试永远不可能成功——
     * 同账户 100 路并发兑换实测 93 路以"账户繁忙"失败，两路并发也各败一半。
     *
     * <p>改为 SQL 侧原子自增后：并发请求在账户行锁上排队，每笔都在最新余额上计算，
     * 无冲突、无重试；余额不足由 {@code balance >= |delta|} 条件拦下（0 行即不足）。
     * 更新后立刻写流水，balance_after 由当前读回取得（普通 SELECT 在 RR 下仍是旧快照）。
     *
     * @throws BizException 余额不足（POINTS_NOT_ENOUGH）
     */
    private int changePoints(Long userId, int delta, String bizType, Long bizId, String remark) {
        // 确保账户存在：不存在则插入 0 余额账户（并发首访由 uk_user 兜底）
        getOrCreateAccount(userId);
        // 原子变更：扣减时带 balance >= |delta| 条件，正数入账不受限
        int updated = accountMapper.update(null, Wrappers.<ReaderPointsAccount>lambdaUpdate()
                .eq(ReaderPointsAccount::getUserId, userId)
                .ge(delta < 0, ReaderPointsAccount::getBalance, -delta)
                // 列级自增由 MyBatis-Plus 生成 `col = col + ?`，不在 Service 里拼 SQL 字符串
                .setIncrBy(ReaderPointsAccount::getBalance, delta)
                .setIncrBy(ReaderPointsAccount::getTotalEarned, Math.max(delta, 0))
                .setIncrBy(ReaderPointsAccount::getTotalSpent, Math.max(-delta, 0))
                .setIncrBy(ReaderPointsAccount::getVersion, 1));
        // 0 行 = 扣减时余额不足（账户刚被 getOrCreateAccount 确保存在，不存在别的 0 行原因）
        if (updated == 0) {
            throw new BizException(ErrorCode.POINTS_NOT_ENOUGH);
        }
        // 当前读回变动后余额：本事务已持有该行 X 锁，这里只是穿透 RR 快照读最新值，不会额外等待
        ReaderPointsAccount latest = accountMapper.selectOne(Wrappers.<ReaderPointsAccount>lambdaQuery()
                .eq(ReaderPointsAccount::getUserId, userId)
                .last("FOR UPDATE"));
        // 账户理论存在，null 兜底 0
        int balanceAfter = latest == null ? 0 : latest.getBalance();
        // 流水与余额同事务：永不出现"变了钱没记账"
        ReaderPointsLog log = new ReaderPointsLog();
        log.setUserId(userId);
        log.setChangeAmount(delta);
        log.setBalanceAfter(balanceAfter);
        log.setBizType(bizType);
        log.setBizId(bizId);
        log.setRemark(remark);
        // 写流水
        logMapper.insert(log);
        // 返回变动后的余额
        return balanceAfter;
    }

    /**
     * 查询当月签到日历：位图优先、DB 兜底并回填。
     *
     * <p>读路径分两级：
     * <ol>
     *   <li>Redis 位图（`BITFIELD GET u{当月天数} 0`，一次往返取整月）命中 → 只补一条
     *       当月最新签到记录拿连续天数，今日已签由位图判定；</li>
     *   <li>位图为零/缺失/异常、或"位图有而 DB 无"（脏缓存）→ 回源 DB，并按 DB 结果回填位图。</li>
     * </ol>
     *
     * <p>位图只是缓存，DB 是事实源：宁可多回源一次，也不返回比 DB 多/少的历史。
     * 连续天数仍取"当月最后一条记录"，与 DB 路径口径完全一致（不改成跨月累计，
     * 否则 Redis 开关一开一关月视图的连续天数就会变）。
     */
    public SignInMonthVO month() {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 取当前月份
        YearMonth month = YearMonth.now();
        // 一级：位图命中则只补一条记录（省掉整月行扫描）
        if (redisEnabled) {
            try {
                // 读整月位图
                List<Integer> bitmapDays = readBitmapDays(userId, month);
                if (bitmapDays != null) {
                    // 位图命中：补查当月最新一条记录拿连续天数
                    ReaderSignIn latest = latestSignInOfMonth(userId, month);
                    // 位图有数据且库里有记录：位图即当月已签天号，连续天数取最新一条
                    if (latest != null) {
                        boolean signedToday = bitmapDays.contains(LocalDate.now().getDayOfMonth());
                        return new SignInMonthVO(month.toString(), bitmapDays, latest.getContinuousDays(), signedToday);
                    }
                    // 位图有、库里无：脏缓存（清库残留等），删键后回源重建，避免"幽灵已签日"
                    clearBitmap(userId, month);
                }
            } catch (Exception e) {
                // 位图读失败不影响可用性，直接回源 DB
                log.warn("Sign-in bitmap read failed, fallback to db: {}", e.getMessage());
            }
        }
        // 二级：DB 事实源（当月记录，日期升序）
        List<ReaderSignIn> list = selectSignInsOfMonth(userId, month);
        // 映射为当月已签的天号集合
        List<Integer> days = list.stream().map(s -> s.getSignDate().getDayOfMonth()).toList();
        // 连续天数取最后一条记录的连续值（记录升序，最后一条即最新）
        int continuous = list.isEmpty() ? 0 : list.get(list.size() - 1).getContinuousDays();
        // 判断今天是否已在已签列表中
        boolean signedToday = list.stream().anyMatch(s -> s.getSignDate().equals(LocalDate.now()));
        // 回填位图：为下一次读命中做准备，失败只记日志
        if (redisEnabled) {
            backfillBitmap(userId, month, list);
        }
        // 返回月份、已签天号、连续天数、今日已签状态
        return new SignInMonthVO(month.toString(), days, continuous, signedToday);
    }

    /** 当月签到记录（日期升序）：月视图回源与位图回填共用同一口径。 */
    private List<ReaderSignIn> selectSignInsOfMonth(Long userId, YearMonth month) {
        return signInMapper.selectList(Wrappers.<ReaderSignIn>lambdaQuery()
                .eq(ReaderSignIn::getUserId, userId)
                // 月初（含）
                .ge(ReaderSignIn::getSignDate, month.atDay(1))
                // 月末（含）
                .le(ReaderSignIn::getSignDate, month.atEndOfMonth())
                // 日期升序
                .orderByAsc(ReaderSignIn::getSignDate));
    }

    /** 当月最新一条签到记录：位图命中时用它补连续天数。 */
    private ReaderSignIn latestSignInOfMonth(Long userId, YearMonth month) {
        // 按日期倒序取 1 条
        List<ReaderSignIn> latest = signInMapper.selectList(Wrappers.<ReaderSignIn>lambdaQuery()
                .eq(ReaderSignIn::getUserId, userId)
                .ge(ReaderSignIn::getSignDate, month.atDay(1))
                .le(ReaderSignIn::getSignDate, month.atEndOfMonth())
                .orderByDesc(ReaderSignIn::getSignDate)
                .last("LIMIT 1"));
        return latest.isEmpty() ? null : latest.get(0);
    }

    /** 位图键：rv:signin:{userId}:{yyyy-MM}，与写入端 markBitmap 共用。 */
    private String signInBitmapKey(Long userId, YearMonth month) {
        return "rv:signin:" + userId + ":" + month;
    }

    /**
     * 读整月位图：`BITFIELD GET u{当月天数} 0` 一次取回（替代逐日 GETBIT 的 N 次往返）。
     *
     * <p>Spring Data Redis 没有直接的 BITFIELD API，只能走 {@link RedisCallback}；
     * 位序低位在前，第 1 天即第 0 位，解析交给 {@link SignInBitmapCodec#decode}。
     *
     * @return 当月已签天号（升序）；null 表示 miss（零值/空列表/无此键），调用方回源 DB
     */
    private List<Integer> readBitmapDays(Long userId, YearMonth month) {
        // 当月天数即位宽
        int daysInMonth = month.lengthOfMonth();
        // 键转字节数组
        byte[] key = signInBitmapKey(userId, month).getBytes(StandardCharsets.UTF_8);
        // 一次 BITFIELD 取整月无符号整数
        List<Long> values = redis.execute((RedisCallback<List<Long>>) connection ->
                connection.bitField(key, BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(daysInMonth))
                        .valueAt(0)));
        // 三类"空"统一视为 miss：null / 空列表 / 全零（Redis 对不存在的键按零返回）
        long rawBits = (values == null || values.isEmpty() || values.get(0) == null) ? 0L : values.get(0);
        if (rawBits == 0L) {
            return null;
        }
        // BITFIELD 的偏移 0 是字段最高位，必须换算成"低位在前"再解码，否则整月错位
        return SignInBitmapCodec.decode(SignInBitmapCodec.fromBitField(rawBits, daysInMonth), daysInMonth);
    }

    /** 按 DB 回填整月位图（逐日置位 + 40 天过期）；失败只记日志，位图只是缓存。 */
    private void backfillBitmap(Long userId, YearMonth month, List<ReaderSignIn> signs) {
        try {
            // 位图键
            String key = signInBitmapKey(userId, month);
            // 逐日置位
            for (ReaderSignIn sign : signs) {
                redis.opsForValue().setBit(key, SignInBitmapCodec.offsetOf(sign.getSignDate().getDayOfMonth()), true);
            }
            // 40 天过期：覆盖当月剩余 + 次月上旬的回看
            redis.expire(key, Duration.ofDays(40));
        } catch (Exception e) {
            // 位图只是缓存，失败只记日志
            log.warn("Sign-in bitmap backfill failed: {}", e.getMessage());
        }
    }

    /** 删除脏位图（位图有、DB 无），下次读走 DB 重建。 */
    private void clearBitmap(Long userId, YearMonth month) {
        try {
            // 删除位图键
            redis.delete(signInBitmapKey(userId, month));
        } catch (Exception e) {
            // 清理失败只记日志
            log.warn("Sign-in bitmap clear failed: {}", e.getMessage());
        }
    }

    /** 分页查询当前用户积分流水（按时间倒序）。 */
    public PageResult<ReaderPointsLog> logs(long current, long size) {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 构造分页对象，页码最小 1、每页上限 100
        Page<ReaderPointsLog> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 查询当前用户流水并按创建时间倒序
        IPage<ReaderPointsLog> result = logMapper.selectPage(page, Wrappers.<ReaderPointsLog>lambdaQuery()
                .eq(ReaderPointsLog::getUserId, userId)
                .orderByDesc(ReaderPointsLog::getCreateTime));
        // 包装为统一分页结果返回
        return PageResult.of(result);
    }

    /** 门户端商品列表（仅上架，按积分价格升序）。 */
    public List<PointsGoods> goods() {
        // 只查上架商品（status=1），价格升序展示更利于引导消费
        return goodsMapper.selectList(Wrappers.<PointsGoods>lambdaQuery()
                .eq(PointsGoods::getStatus, 1)
                .orderByAsc(PointsGoods::getPointsPrice));
    }

    /** 管理端商品列表（含下架商品）。 */
    public List<PointsGoods> allGoods() {
        // 管理端不做状态过滤，全量按积分价格升序返回
        return goodsMapper.selectList(Wrappers.<PointsGoods>lambdaQuery()
                .orderByAsc(PointsGoods::getPointsPrice));
    }

    /** 新建 / 更新积分商品（管理端）。 */
    @Transactional
    public PointsGoods saveGoods(Long id, com.readverse.content.dto.GoodsSaveRequest request) {
        // id 为空表示新建，否则从库中查出待更新实体
        PointsGoods goods = id == null ? new PointsGoods() : goodsMapper.selectById(id);
        // 更新路径但商品不存在时抛出未找到
        if (goods == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        // 逐字段落写入请求值
        goods.setName(request.name());
        goods.setType(request.type());
        goods.setPointsPrice(request.pointsPrice());
        goods.setStock(request.stock());
        // status 缺省默认上架
        goods.setStatus(request.status() == null ? 1 : request.status());
        goods.setConfigJson(request.configJson());
        // 区分新建与更新分支
        if (id == null) {
            // 新建：插入
            goodsMapper.insert(goods);
        } else {
            // 更新：按主键更新
            goodsMapper.updateById(goods);
        }
        // 返回写库后的商品实体
        return goods;
    }

    /** 删除积分商品（管理端）。 */
    @Transactional
    public void deleteGoods(Long id) {
        // 按主键物理删除商品
        goodsMapper.deleteById(id);
    }

    /**
     * 积分兑换：同一事务内完成——订单 claim 落库 → 库存原子扣减 →
     * 积分扣减 → 权益发放。
     *
     * <p>幂等与防超卖设计：
     * <ul>
     *   <li>幂等键为必填契约；首次请求以订单插入作为并发 claim（uk_order_idem 仲裁），
     *       撞键时用当前读回查并发 winner 并返回其订单，网络重试不会重复扣积分；</li>
     *   <li>订单 claim 先于一切副作用：撞键路径直接返回，不会留下"扣了库存却没订单"的脏写；</li>
     *   <li>库存扣减用 "stock > 0" 条件更新，更新行数为 0 即售罄，原子防超卖；</li>
     *   <li>权益发放 claim 先行：已持有同目标时撞 uk_entitlement，转为续期叠加（不从今天重算），
     *       杜绝"扣了积分却拿不到更长的阅读权"。</li>
     * </ul>
     *
     * <p>死锁重试（TICKET 09 运行期实证）：同幂等键高并发时，多个输家都会在
     * `SELECT ... FOR UPDATE` 回查 winner 时持有 S 锁并升级为 X 锁——InnoDB 检测到
     * 对称升级环，回滚其中一个（1213 → DeadlockLoserDataAccessException → 500）。
     * 这是<b>瞬时</b>错误：整事务已被数据库回滚，只需在新事务里重跑一次，
     * 幂等预查就会命中 winner 并返回其订单。故本方法不含 @Transactional，
     * 用 {@link TransactionTemplate} 包住事务体，捕获 {@link PessimisticLockingFailureException} 后重试。
     *
     * @throws BizException 商品不存在/已下架、库存不足（EXCHANGE_OUT_OF_STOCK）、积分不足
     */
    public ExchangeResultVO exchange(ExchangeRequest request) {
        // 无限循环 + 内部按次数退出：每次尝试都是独立事务
        for (int attempt = 1; ; attempt++) {
            try {
                // 每次尝试都是独立事务：死锁被回滚后必须新开事务才能重新读到 winner
                return transactionTemplate.execute(status -> doExchange(request));
            } catch (PessimisticLockingFailureException lockFailure) {
                // 重试次数用尽：原样抛出（全局处理器转 500，便于告警发现异常热点）
                if (attempt >= EXCHANGE_MAX_ATTEMPTS) {
                    throw lockFailure;
                }
                // 记录重试日志
                log.warn("Exchange lock conflict, retry {}/{}: {}", attempt, EXCHANGE_MAX_ATTEMPTS,
                        lockFailure.getMessage());
                // 线性退避几毫秒，避免立刻撞回同一把锁
                try {
                    Thread.sleep(5L * attempt);
                } catch (InterruptedException interrupted) {
                    // 恢复中断标志并放弃重试
                    Thread.currentThread().interrupt();
                    throw lockFailure;
                }
            }
        }
    }

    /** 兑换事务体：订单 claim → 库存扣减 → 积分扣减 → 权益发放，任一步失败整体回滚。 */
    private ExchangeResultVO doExchange(ExchangeRequest request) {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 取幂等键
        String idempotencyKey = request.idempotencyKey();
        // 幂等预查：顺序重试的快路径，不触碰任何锁
        PointsExchangeOrder existing = findOrder(userId, idempotencyKey);
        if (existing != null) {
            // 命中已有订单：复用其结果
            return resultOf(existing, userId);
        }
        // 查出目标商品
        PointsGoods goods = goodsMapper.selectById(request.goodsId());
        // 商品不存在或已下架（status != 1）直接拒绝兑换
        if (goods == null || goods.getStatus() == null || goods.getStatus() != 1) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在或已下架");
        }
        // 虚拟券的权益目标类型：BOOK_* → 书籍权益，CHAPTER_* → 章节权益，其余（COUPON 等）为 null
        String targetType = resolveTargetType(goods.getType());
        // 需要目标的商品必须带 targetId：否则会扣分却发不出权益，等于"花了积分买不到东西"。
        // 放在订单 claim 之前——此时未写订单、未扣库存、未扣积分，拒绝是零副作用。
        if (targetType != null && request.targetId() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该商品需要指定解锁目标，请在书籍或章节页兑换");
        }
        // 构建兑换订单实体：claim 先行，插入成功即占住本次幂等键
        PointsExchangeOrder order = new PointsExchangeOrder();
        // 订单号 = RV + yyyyMMdd + 当日自增序列；Redis 不可用时生成器内部回退时间戳方案
        order.setOrderNo(orderNoFactory.next());
        order.setUserId(userId);
        order.setGoodsId(goods.getId());
        // 订单锁定商品当时的积分价
        order.setPointsCost(goods.getPointsPrice());
        order.setStatus("SUCCESS");
        // 优惠券码 = 随机 8 位十六进制大写
        order.setCouponCode("RVC" + Long.toHexString(ThreadLocalRandom.current().nextLong(0x100000000L, 0xFFFFFFFFFL)).toUpperCase());
        // 记录幂等键，便于后续重复请求识别
        order.setIdempotencyKey(idempotencyKey);
        try {
            // uk_order_idem 是并发仲裁点：先插入者赢得本次兑换
            orderMapper.insert(order);
        } catch (DuplicateKeyException duplicate) {
            // 并发同键：winner 已提交；必须当前读回查，普通 SELECT 在 RR 快照下看不到
            PointsExchangeOrder winner = findOrderForUpdate(userId, idempotencyKey);
            // 回查不到说明撞的是订单号而非幂等键，原样抛出交给上层
            if (winner == null) {
                throw duplicate;
            }
            // 命中 winner：复用其结果
            return resultOf(winner, userId);
        }
        // 条件更新原子扣库存：stock > 0 不满足时 updated=0，即售罄
        int stockUpdated = goodsMapper.update(null, Wrappers.<PointsGoods>lambdaUpdate()
                .eq(PointsGoods::getId, goods.getId())
                .gt(PointsGoods::getStock, 0)
                .setDecrBy(PointsGoods::getStock, 1));
        // 库存不足时条件不满足，更新行数为 0 → 判定售罄（订单 claim 随事务回滚）
        if (stockUpdated == 0) {
            throw new BizException(ErrorCode.EXCHANGE_OUT_OF_STOCK);
        }

        // 扣减积分（负数 delta），与库存扣减、订单同处一个事务，任一失败整体回滚
        int balance = changePoints(userId, -goods.getPointsPrice(), "EXCHANGE", order.getId(),
                "兑换 " + goods.getName());

        // 发放权益（BOOK/CHAPTER 类商品）：持有同目标时转为续期叠加，积分不会白扣
        if (targetType != null) {
            grantOrRenewEntitlement(userId, targetType, request.targetId());
        }
        // 返回本次兑换结果：订单号、券码、成本积分、剩余余额、订单状态
        return new ExchangeResultVO(order.getOrderNo(), order.getCouponCode(),
                goods.getPointsPrice(), balance, order.getStatus());
    }

    /** 按（用户，幂等键）查订单：一致性读，用于顺序重试的快路径。 */
    private PointsExchangeOrder findOrder(Long userId, String idempotencyKey) {
        return orderMapper.selectOne(Wrappers.<PointsExchangeOrder>lambdaQuery()
                .eq(PointsExchangeOrder::getUserId, userId)
                .eq(PointsExchangeOrder::getIdempotencyKey, idempotencyKey));
    }

    /**
     * 按（用户，幂等键）当前读订单。
     *
     * <p>MySQL 默认 REPEATABLE READ：事务首读已建立快照，普通 SELECT 看不到
     * 并发事务刚提交的 winner，必须用加锁读（FOR UPDATE）穿透快照。
     */
    private PointsExchangeOrder findOrderForUpdate(Long userId, String idempotencyKey) {
        return orderMapper.selectOne(Wrappers.<PointsExchangeOrder>lambdaQuery()
                .eq(PointsExchangeOrder::getUserId, userId)
                .eq(PointsExchangeOrder::getIdempotencyKey, idempotencyKey)
                .last("FOR UPDATE"));
    }

    /**
     * 商品类型 → 权益目标类型：type 含 BOOK 发书籍权益、含 CHAPTER 发章节权益，
     * 其余（COUPON 等券码）返回 {@code null}，表示该商品不需要解锁目标。
     *
     * <p>兑换校验与权益发放共用这一个判断，避免"校验说不需要目标、发放却按需要处理"的语义漂移。
     */
    private static String resolveTargetType(String goodsType) {
        // 转大写，null 视为空串
        String type = goodsType == null ? "" : goodsType.toUpperCase();
        // 含 BOOK → BOOK；含 CHAPTER → CHAPTER；其余 null
        return type.contains("BOOK") ? "BOOK" : type.contains("CHAPTER") ? "CHAPTER" : null;
    }

    /**
     * 发放或续期阅读权益：同一 (user, targetType, targetId) 只允许一行，重复购买 = 续期。
     *
     * <p>与订单 claim 同构的并发范式（不预查）：
     * <ol>
     *   <li>直接 insert 抢占 uk_entitlement，正常路径零额外查询；</li>
     *   <li>撞键说明已持有（自己买过，或并发 winner 刚提交）→ 当前读回查该行；</li>
     *   <li>续期基准 = max(now, 现有过期时间) + N 天——早买不缩短，过期从今天重新起算；
     *       同时 status 置 1，管理员停用过的权益在用户重新付费后恢复可用。</li>
     * </ol>
     *
     * <p>为什么不"先 SELECT ... FOR UPDATE 再 insert"：两个事务对不存在的行各拿兼容的间隙锁，
     * 随后 INSERT 互等形成死锁（1213 → DeadlockLoserDataAccessException，属并发类异常，
     * 与 DataIntegrityViolationException 是兄弟分支，接不住）。
     */
    private void grantOrRenewEntitlement(Long userId, String targetType, Long targetId) {
        // 当前时刻
        LocalDateTime now = LocalDateTime.now();
        // 组装待发放权益：兑换所得，有效期取配置
        ReaderEntitlement entitlement = new ReaderEntitlement();
        entitlement.setUserId(userId);
        entitlement.setTargetType(targetType);
        entitlement.setTargetId(targetId);
        entitlement.setSource("EXCHANGE");
        entitlement.setStatus(1);
        entitlement.setExpireTime(now.plusDays(entitlementDays));
        try {
            // 直接插入抢占唯一键，正常路径零额外查询
            entitlementMapper.insert(entitlement);
            return;
        } catch (DataIntegrityViolationException alreadyOwned) {
            // 撞键 = 已持有：当前读回查该行后转为续期
            ReaderEntitlement owned = findEntitlementForUpdate(userId, targetType, targetId);
            if (owned == null) {
                // 理论不可达（撞键必有行），防御性重抛以免掩盖真实约束冲突
                throw alreadyOwned;
            }
            // 续期基准：未过期从原过期时间叠加，已过期/永久从今天起算
            LocalDateTime base = owned.getExpireTime() == null || owned.getExpireTime().isBefore(now)
                    ? now : owned.getExpireTime();
            // 只更新时长与状态，不整行覆盖（避免把并发/治理写过的其他字段写回旧值）
            entitlementMapper.update(null, Wrappers.<ReaderEntitlement>lambdaUpdate()
                    .eq(ReaderEntitlement::getId, owned.getId())
                    .set(ReaderEntitlement::getExpireTime, base.plusDays(entitlementDays))
                    .set(ReaderEntitlement::getStatus, 1));
        }
    }

    /** 按（用户，目标类型，目标 ID）当前读权益行：RR 下普通 SELECT 看不到并发刚提交的行。 */
    private ReaderEntitlement findEntitlementForUpdate(Long userId, String targetType, Long targetId) {
        return entitlementMapper.selectOne(Wrappers.<ReaderEntitlement>lambdaQuery()
                .eq(ReaderEntitlement::getUserId, userId)
                .eq(ReaderEntitlement::getTargetType, targetType)
                .eq(ReaderEntitlement::getTargetId, targetId)
                .last("FOR UPDATE"));
    }

    /** 幂等命中：复用原订单结果，并回显账户当前余额。 */
    private ExchangeResultVO resultOf(PointsExchangeOrder order, Long userId) {
        // 取账户（懒创建）
        ReaderPointsAccount account = getOrCreateAccount(userId);
        return new ExchangeResultVO(order.getOrderNo(), order.getCouponCode(),
                order.getPointsCost(), account.getBalance(), order.getStatus());
    }

    /** 分页查询当前用户的兑换订单。 */
    public PageResult<PointsExchangeOrder> orders(long current, long size) {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 构造分页对象，页码最小 1、每页上限 100
        Page<PointsExchangeOrder> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 查询当前用户订单并按创建时间倒序
        IPage<PointsExchangeOrder> result = orderMapper.selectPage(page, Wrappers.<PointsExchangeOrder>lambdaQuery()
                .eq(PointsExchangeOrder::getUserId, userId)
                .orderByDesc(PointsExchangeOrder::getCreateTime));
        // 包装为统一分页结果返回
        return PageResult.of(result);
    }

    /** 管理端：分页查询全部兑换订单。 */
    public PageResult<PointsExchangeOrder> adminOrders(long current, long size) {
        // 构造分页对象，页码最小 1、每页上限 100
        Page<PointsExchangeOrder> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 全量订单按创建时间倒序查询（管理侧不做用户过滤）
        IPage<PointsExchangeOrder> result = orderMapper.selectPage(page, Wrappers.<PointsExchangeOrder>lambdaQuery()
                .orderByDesc(PointsExchangeOrder::getCreateTime));
        // 包装为统一分页结果返回
        return PageResult.of(result);
    }

    /**
     * 对账：核对"流水求和 == 账户余额"，返回差异清单（空列表即全部一致）。
     * 流水是事实来源，余额出现偏差时可依据流水修正（{@link #fixReconcile()}）。
     *
     * <p>底层是一条聚合 SQL（{@code ReaderPointsAccountMapper#selectDriftedAccounts}），
     * 不再逐用户查流水；返回结构保持字符串列表，管理端页面无需改动。
     */
    public List<String> reconcile() {
        // 聚合查询直接返回差异账户：user_id / balance / 流水和
        List<ReconcileDiffVO> drifted = accountMapper.selectDriftedAccounts();
        List<String> diffs = new ArrayList<>(drifted.size());
        for (ReconcileDiffVO diff : drifted) {
            // 与旧实现的文案保持一致，前端展示逻辑不变
            diffs.add("user=" + diff.getUserId() + " balance=" + diff.getBalance() + " ledger=" + diff.getLedger());
        }
        return diffs;
    }

    /**
     * 一键修正：把每个差异账户的余额改回流水求和，并留下一条 RECONCILE_FIX 流水。
     *
     * <p>修正后不变式恒成立：余额 = 流水和，且修正流水金额为 0（不引入新的积分流动），
     * 因此 {@code sum(log)} 不变、下一次对账必然为 0。
     *
     * <p>逐户用 {@code FOR UPDATE} 当前读账户：与用户并发的签到/兑换互斥，
     * 避免"读到旧余额 → 覆盖并发写入"的丢失更新。
     *
     * <p>RECONCILE_FIX 流水的 {@code biz_id} 为 NULL 是<b>故意</b>的：uk_points_biz
     * 对 NULL 不去重，同一账户多次修正才不会撞唯一键——这是全仓唯一豁免
     * "流水 bizId 非空"约定的类型。
     */
    @Transactional
    public ReconcileFixResultVO fixReconcile() {
        // 先检出（快照），再逐户当前读复核：检出后账户可能已被并发业务自愈
        List<ReconcileDiffVO> drifted = accountMapper.selectDriftedAccounts();
        List<String> details = new ArrayList<>();
        int fixed = 0;
        for (ReconcileDiffVO diff : drifted) {
            // 当前读账户（FOR UPDATE），与并发业务互斥
            ReaderPointsAccount account = accountMapper.selectOne(Wrappers.<ReaderPointsAccount>lambdaQuery()
                    .eq(ReaderPointsAccount::getUserId, diff.getUserId())
                    .last("FOR UPDATE"));
            if (account == null) {
                // 账户在对账期间被删（理论不可达），跳过
                continue;
            }
            // 以当前读的账户重算，避免用快照里的旧余额
            int ledger = logMapper.sumChangeAmount(account.getUserId());
            int delta = ledger - account.getBalance();
            if (delta == 0) {
                // 并发业务已把它改对，本次无需修正
                details.add("user=" + account.getUserId() + " 已一致，跳过");
                continue;
            }
            // 余额置为流水和；累计获得/消费按 delta 符号同步，保持投影自洽
            accountMapper.update(null, Wrappers.<ReaderPointsAccount>lambdaUpdate()
                    .eq(ReaderPointsAccount::getId, account.getId())
                    .set(ReaderPointsAccount::getBalance, ledger)
                    .set(ReaderPointsAccount::getTotalEarned,
                            account.getTotalEarned() + Math.max(delta, 0))
                    .set(ReaderPointsAccount::getTotalSpent,
                            account.getTotalSpent() + Math.max(-delta, 0))
                    .set(ReaderPointsAccount::getVersion, account.getVersion() + 1));
            // 修正留痕：金额记 0。
            // 为什么不记 delta：读者账上的"应扣未扣"已经发生，余额修正只是把投影拉回事实，
            // 没有新的积分流动。若把 delta 记进流水，sum(log) 会跟着变，修正后的
            // "sum(log) == balance" 立刻又破——差额会被这笔调整流水重新制造一遍。
            ReaderPointsLog log = new ReaderPointsLog();
            log.setUserId(account.getUserId());
            log.setChangeAmount(0);
            log.setBalanceAfter(ledger);
            log.setBizType("RECONCILE_FIX");
            // biz_id 故意留空：uk_points_biz 对 NULL 不去重，允许多次修正
            log.setBizId(null);
            log.setRemark("对账修正 balance=" + (ledger - delta) + " -> ledger=" + ledger);
            logMapper.insert(log);

            // 修正计数与明细
            fixed++;
            details.add("user=" + account.getUserId() + " balance=" + (ledger - delta) + " -> ledger=" + ledger);
        }
        if (fixed > 0) {
            // 有修正时告警留痕
            log.warn("Points reconcile fixed {} accounts: {}", fixed, details);
        }
        return new ReconcileFixResultVO(drifted.size(), fixed, details);
    }

    /**
     * 懒创建积分账户：首次访问时插入余额 0 的账户；
     * 并发首访撞 user_id 唯一键时重新查询返回已建账户。
     */
    private ReaderPointsAccount getOrCreateAccount(Long userId) {
        // 先按用户 id 查询账户
        ReaderPointsAccount account = accountMapper.selectOne(Wrappers.<ReaderPointsAccount>lambdaQuery()
                .eq(ReaderPointsAccount::getUserId, userId));
        // 已存在则直接返回
        if (account != null) {
            return account;
        }
        // 不存在则新建一个 0 余额账户
        account = new ReaderPointsAccount();
        account.setUserId(userId);
        account.setBalance(0);
        account.setTotalEarned(0);
        account.setTotalSpent(0);
        account.setVersion(0);
        try {
            // 尝试插入新账户
            accountMapper.insert(account);
            return account;
        } catch (DataIntegrityViolationException e) {
            // 并发首访撞 unique(user_id)：重查，此时应已有其他线程创建的账户
            ReaderPointsAccount existing = accountMapper.selectOne(Wrappers.<ReaderPointsAccount>lambdaQuery()
                    .eq(ReaderPointsAccount::getUserId, userId));
            if (existing != null) {
                // 返回并发线程已建好的账户
                return existing;
            }
            // 极端情况下确实仍无账户，则上抛原始异常
            throw e;
        }
    }

    /** 签到 Bitmap 展示加速：key=rv:signin:{userId}:{年月}，位偏移=日-1，40 天过期。 */
    private void markBitmap(Long userId, LocalDate date) {
        // Redis 未启用则跳过 Bitmap 写入
        if (!redisEnabled) {
            return;
        }
        try {
            // 构建 Bitmap 键：用户 + 年月
            YearMonth month = YearMonth.from(date);
            String key = signInBitmapKey(userId, month);
            // 键不存在（首次写入 / 缓存被清空 / Redis 重启）：先按 DB 回填整月，
            // 否则位图只剩今天这一位，月视图会少显示本月更早的历史
            if (!Boolean.TRUE.equals(redis.hasKey(key))) {
                backfillBitmap(userId, month, selectSignInsOfMonth(userId, month));
            }
            // 以「日-1」为位偏移置 1，标记该日已签到
            redis.opsForValue().setBit(key, SignInBitmapCodec.offsetOf(date.getDayOfMonth()), true);
            // 设置 40 天有效期，避免冷数据长期占用内存
            redis.expire(key, Duration.ofDays(40));
        } catch (Exception e) {
            // Bitmap 仅作展示加速，写入失败只记日志，不影响签到主流程
            log.warn("Sign-in bitmap update failed: {}", e.getMessage());
        }
    }
}
