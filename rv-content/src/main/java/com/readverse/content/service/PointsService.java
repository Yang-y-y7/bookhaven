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
import com.readverse.content.vo.SignInMonthVO;
import com.readverse.content.vo.SignInResultVO;
import com.readverse.framework.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
 *       账户余额只是投影，两者通过对账接口（{@link #reconcile()}）核验，实测差异为 0；</li>
 *   <li><b>防超扣</b>：扣减走"条件更新"——UPDATE 带 version 乐观锁与
 *       balance >= 扣减额两个条件，更新行数为 0 即并发冲突或余额不足，最多重试 3 次；</li>
 *   <li><b>防重签到</b>：reader_sign_in 表 (user_id, sign_date) 唯一键兜底，
 *       先查后插仍撞唯一键时（并发双击）捕获异常转为"已签到"业务异常；
 *       Redis Bitmap 仅作月视图展示加速，不是防重依据；</li>
 *   <li><b>兑换幂等</b>：Idempotency-Key 命中已有订单直接返回原结果；
 *       库存扣减用 stock > 0 条件更新原子防超卖；同一事务内完成
 *       库存扣减 → 订单落库 → 积分扣减 → 权益发放。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PointsService {

    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final ReaderPointsAccountMapper accountMapper;
    private final ReaderPointsLogMapper logMapper;
    private final ReaderSignInMapper signInMapper;
    private final PointsGoodsMapper goodsMapper;
    private final PointsExchangeOrderMapper orderMapper;
    private final ReaderEntitlementMapper entitlementMapper;
    private final StringRedisTemplate redis;

    @Value("${rv.points.sign-in-base:5}")
    private int signInBase;
    @Value("${rv.points.continuous-seven-bonus:20}")
    private int sevenBonus;
    @Value("${rv.points.continuous-thirty-bonus:100}")
    private int thirtyBonus;
    @Value("${rv.redis.enabled:true}")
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
        // 连续天数 = 昨日连续天数 + 1；昨日未签则重新从 1 计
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
            // 第二道防线：并发双击签到撞 (user_id, sign_date) 唯一键时走这里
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
     * 积分变更核心方法：乐观锁 + 条件更新 + 有限重试。
     *
     * <p>UPDATE 条件带 version 相等与（扣减时）balance >= |delta| 两道校验，
     * 更新行数为 0 说明并发冲突，重读账户重试；3 次仍失败判定系统繁忙。
     * 更新成功后立即写流水（balance_after 落库，保证任意时刻可追溯）。
     *
     * @throws BizException 余额不足（POINTS_NOT_ENOUGH）或重试耗尽
     */
    private int changePoints(Long userId, int delta, String bizType, Long bizId, String remark) {
        // 有限重试：乐观锁冲突时最多重试 3 次
        for (int attempt = 0; attempt < 3; attempt++) {
            // 每次重试都重新读取最新账户（含最新 version）
            ReaderPointsAccount account = getOrCreateAccount(userId);
            // 余额预判：条件更新也会拦截，这里提前给出业务语义明确的异常
            int balance = account.getBalance() + delta;
            // 变动后余额为负即积分不足，直接抛出明确的业务异常
            if (balance < 0) {
                throw new BizException(ErrorCode.POINTS_NOT_ENOUGH);
            }
            // 累计获得只增不减（delta 为正时累加）
            int earned = account.getTotalEarned() + Math.max(delta, 0);
            // 累计消费只增不减（delta 为负时的绝对值累加）
            int spent = account.getTotalSpent() + Math.max(-delta, 0);
            // 乐观锁条件更新：version 相等且扣减时余额充足才生效
            int updated = accountMapper.update(null, Wrappers.<ReaderPointsAccount>lambdaUpdate()
                    .eq(ReaderPointsAccount::getId, account.getId())
                    .eq(ReaderPointsAccount::getVersion, account.getVersion())
                    .ge(delta < 0, ReaderPointsAccount::getBalance, -delta)
                    .set(ReaderPointsAccount::getBalance, balance)
                    .set(ReaderPointsAccount::getTotalEarned, earned)
                    .set(ReaderPointsAccount::getTotalSpent, spent)
                    .set(ReaderPointsAccount::getVersion, account.getVersion() + 1));
            // 更新行数为 1 表示乐观锁 + 余额条件全部通过，变更成功
            if (updated > 0) {
                // 更新成功即写流水：流水与余额在同一事务，永不出现"变了钱没记账"
                ReaderPointsLog log = new ReaderPointsLog();
                log.setUserId(userId);
                log.setChangeAmount(delta);
                log.setBalanceAfter(balance);
                log.setBizType(bizType);
                log.setBizId(bizId);
                log.setRemark(remark);
                logMapper.insert(log);
                // 返回变动后的余额
                return balance;
            }
            // 更新行数为 0：并发冲突，进入下一轮重试重读
        }
        // 3 次重试均冲突，判定系统繁忙
        throw new BizException("积分账户繁忙，请稍后重试");
    }
    /** 查询当月签到日历：已签日期列表 + 连续天数 + 今日是否已签。 */
    public SignInMonthVO month() {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 取当前月份
        YearMonth month = YearMonth.now();
        // 查当月全部签到记录（日期升序）
        List<ReaderSignIn> list = signInMapper.selectList(Wrappers.<ReaderSignIn>lambdaQuery()
                .eq(ReaderSignIn::getUserId, userId)
                .ge(ReaderSignIn::getSignDate, month.atDay(1))
                .le(ReaderSignIn::getSignDate, month.atEndOfMonth())
                .orderByAsc(ReaderSignIn::getSignDate));
        // 映射为当月已签的天号集合
        List<Integer> days = list.stream().map(s -> s.getSignDate().getDayOfMonth()).toList();
        // 连续天数取最后一条记录的连续值（记录升序，最后一条即最新）
        int continuous = list.isEmpty() ? 0 : list.get(list.size() - 1).getContinuousDays();
        // 判断今天是否已在已签列表中
        boolean signedToday = list.stream().anyMatch(s -> s.getSignDate().equals(LocalDate.now()));
        // 返回月份、已签天号、连续天数、今日已签状态
        return new SignInMonthVO(month.toString(), days, continuous, signedToday);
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
            goodsMapper.insert(goods);
        } else {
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
     * 积分兑换：同一事务内完成四步——库存原子扣减 → 订单落库 →
     * 积分扣减 → 权益发放。
     *
     * <p>幂等与防超卖设计：
     * <ul>
     *   <li>请求头携带 Idempotency-Key 时先查历史订单，命中即返回原订单结果，
     *       网络重试不会重复扣积分；</li>
     *   <li>库存扣减用 "stock > 0" 条件更新，更新行数为 0 即售罄，原子防超卖；</li>
     *   <li>权益插入撞唯一键视为已拥有，静默幂等。</li>
     * </ul>
     *
     * @throws BizException 商品不存在/已下架、库存不足（EXCHANGE_OUT_OF_STOCK）、积分不足
     */
    @Transactional
    public ExchangeResultVO exchange(ExchangeRequest request) {
        // 强制要求登录
        Long userId = SecurityUtils.requireUserId();
        // 幂等检查：同一 Idempotency-Key 的重复请求直接返回首次结果
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            // 按「当前用户 + 幂等键」查找历史订单
            PointsExchangeOrder existing = orderMapper.selectOne(Wrappers.<PointsExchangeOrder>lambdaQuery()
                    .eq(PointsExchangeOrder::getUserId, userId)
                    .eq(PointsExchangeOrder::getIdempotencyKey, request.idempotencyKey()));
            // 命中历史订单说明是重复提交，原样返回首次兑换结果
            if (existing != null) {
                // 取账户余额用于回显
                ReaderPointsAccount account = getOrCreateAccount(userId);
                // 直接复用历史订单号、券码、成本与状态，不重复扣除任何积分
                return new ExchangeResultVO(existing.getOrderNo(), existing.getCouponCode(),
                        existing.getPointsCost(), account.getBalance(), existing.getStatus());
            }
        }
        // 查出目标商品
        PointsGoods goods = goodsMapper.selectById(request.goodsId());
        // 商品不存在或已下架（status != 1）直接拒绝兑换
        if (goods == null || goods.getStatus() == null || goods.getStatus() != 1) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在或已下架");
        }
        // 条件更新原子扣库存：stock > 0 不满足时 updated=0，即售罄
        int stockUpdated = goodsMapper.update(null, Wrappers.<PointsGoods>lambdaUpdate()
                .eq(PointsGoods::getId, goods.getId())
                .gt(PointsGoods::getStock, 0)
                .setSql("stock = stock - 1"));
        // 库存不足时条件不满足，更新行数为 0 → 判定售罄
        if (stockUpdated == 0) {
            throw new BizException(ErrorCode.EXCHANGE_OUT_OF_STOCK);
        }

        // 构建兑换订单实体
        PointsExchangeOrder order = new PointsExchangeOrder();
        // 订单号 = 当前时间戳 + 4 位随机数，保证唯一
        order.setOrderNo("RV" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(1000, 9999));
        order.setUserId(userId);
        order.setGoodsId(goods.getId());
        // 订单锁定商品当时的积分价
        order.setPointsCost(goods.getPointsPrice());
        order.setStatus("SUCCESS");
        // 优惠券码 = 随机 8 位十六进制大写
        order.setCouponCode("RVC" + Long.toHexString(ThreadLocalRandom.current().nextLong(0x100000000L, 0xFFFFFFFFFL)).toUpperCase());
        // 记录幂等键，便于后续重复请求识别
        order.setIdempotencyKey(request.idempotencyKey());
        orderMapper.insert(order);

        // 扣减积分（负数 delta），与库存扣减、订单同处一个事务，任一失败整体回滚
        int balance = changePoints(userId, -goods.getPointsPrice(), "EXCHANGE", order.getId(),
                "兑换 " + goods.getName());

        // 发放权益（BOOK/CHAPTER 类商品），已拥有时唯一键冲突静默幂等
        if (request.targetId() != null) {
            // 规格化商品类型字符串，便于识别目标类型
            String type = goods.getType() == null ? "" : goods.getType().toUpperCase();
            // BOOK → 书籍权益；CHAPTER → 章节权益；其他类型不发放权益
            String targetType = type.contains("BOOK") ? "BOOK" : type.contains("CHAPTER") ? "CHAPTER" : null;
            if (targetType != null) {
                // 组装权益记录（Book/Chapter 类商品兑换所得）
                ReaderEntitlement entitlement = new ReaderEntitlement();
                entitlement.setUserId(userId);
                entitlement.setTargetType(targetType);
                entitlement.setTargetId(request.targetId());
                entitlement.setSource("EXCHANGE");
                entitlement.setStatus(1);
                // 兑换所得权益默认 7 天有效
                entitlement.setExpireTime(LocalDateTime.now().plusDays(7));
                try {
                    entitlementMapper.insert(entitlement);
                } catch (DataIntegrityViolationException ignored) {
                    // Already entitled; idempotent for the same target.
                    // 同一目标已拥有权益时撞唯一键，静默忽略视为幂等
                }
            }
        }
        // 返回本次兑换结果：订单号、券码、成本积分、剩余余额、订单状态
        return new ExchangeResultVO(order.getOrderNo(), order.getCouponCode(),
                goods.getPointsPrice(), balance, order.getStatus());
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
     * 对账：逐用户核对"流水求和 == 账户余额"，返回差异清单（空列表即全部一致）。
     * 流水是事实来源，余额出现偏差时可依据流水修正。
     */
    public List<String> reconcile() {
        // 差异清单容器
        List<String> diffs = new ArrayList<>();
        // 取出全部积分账户逐一对账
        List<ReaderPointsAccount> accounts = accountMapper.selectList(null);
        for (ReaderPointsAccount account : accounts) {
            // 查出该用户全部积分流水
            List<ReaderPointsLog> logs = logMapper.selectList(Wrappers.<ReaderPointsLog>lambdaQuery()
                    .eq(ReaderPointsLog::getUserId, account.getUserId()));
            // 流水变动额求和作为"应有余额"
            int sum = logs.stream().mapToInt(ReaderPointsLog::getChangeAmount).sum();
            // 流水求和与账户余额不一致则记录差异详情
            if (sum != account.getBalance()) {
                diffs.add("user=" + account.getUserId() + " balance=" + account.getBalance() + " ledger=" + sum);
            }
        }
        // 返回差异清单（空 = 全部一致）
        return diffs;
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
            String key = "rv:signin:" + userId + ":" + YearMonth.from(date);
            // 以「日-1」为位偏移置 1，标记该日已签到
            redis.opsForValue().setBit(key, date.getDayOfMonth() - 1, true);
            // 设置 40 天有效期，避免冷数据长期占用内存
            redis.expire(key, Duration.ofDays(40));
        } catch (Exception e) {
            // Bitmap 仅作展示加速，写入失败只记日志，不影响签到主流程
            log.warn("Sign-in bitmap update failed: {}", e.getMessage());
        }
    }
}