package com.readverse.content.controller.portal;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.dto.ExchangeRequest;
import com.readverse.content.entity.PointsExchangeOrder;
import com.readverse.content.entity.PointsGoods;
import com.readverse.content.entity.ReaderPointsLog;
import com.readverse.content.service.PointsService;
import com.readverse.content.vo.ExchangeResultVO;
import com.readverse.content.vo.PointsAccountVO;
import com.readverse.content.vo.SignInMonthVO;
import com.readverse.content.vo.SignInResultVO;
import com.readverse.framework.ratelimit.RateLimit;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 积分接口：账户概览、流水、商品、兑换、订单、签到（登录用户）。
 */
@RestController
@RequestMapping("/api/portal")
@RequiredArgsConstructor
public class PortalPointsController {

    private final PointsService pointsService;

    /** 积分账户概览：余额/累计获得/累计消费，账户不存在懒创建。 */
    @GetMapping("/points/account")
    public R<PointsAccountVO> account() {
        return R.ok(pointsService.account());
    }

    /** 积分流水分页：按时间倒序，签到/兑换等全部变动均可追溯。 */
    @GetMapping("/points/logs")
    public R<PageResult<ReaderPointsLog>> logs(@RequestParam(defaultValue = "1") long current,
                                               @RequestParam(defaultValue = "10") long size) {
        return R.ok(pointsService.logs(current, size));
    }

    /** 商品列表：仅上架商品，按积分价格升序。 */
    @GetMapping("/points/goods")
    public R<List<PointsGoods>> goods() {
        return R.ok(pointsService.goods());
    }

    /**
     * 积分兑换：Idempotency-Key 幂等 + 原子扣库存，重试不重复扣分。
     *
     * <p>限流 5 次/分钟（USER 维度）：幂等键只防"同一请求重复提交"，
     * 防不住换不同 key 刷单抢库存的脚本；5 次留足挑商品与失败重试的空间。
     */
    @RateLimit(key = "'points:exchange'", permits = 5, windowSeconds = 60, dimension = "USER")
    @PostMapping("/points/exchange")
    public R<ExchangeResultVO> exchange(@Valid @RequestBody ExchangeRequest request) {
        // 幂等键由前端生成（UUID），同一 key 重复提交返回首次兑换结果
        return R.ok(pointsService.exchange(request));
    }

    /** 我的兑换订单分页。 */
    @GetMapping("/points/orders")
    public R<PageResult<PointsExchangeOrder>> orders(@RequestParam(defaultValue = "1") long current,
                                                     @RequestParam(defaultValue = "10") long size) {
        return R.ok(pointsService.orders(current, size));
    }

    /**
     * 每日签到：连续 7/30 天有额外奖励，重复签到返回业务异常。
     *
     * <p>限流 3 次/分钟（USER 维度）：业务层"每天一次"每次都要查一次库才拒，
     * 限流把这层挡在切面之前；3 次给正常用户留重试（网络抖动、连点两次）的空间。
     */
    @RateLimit(key = "'points:sign-in'", permits = 3, windowSeconds = 60, dimension = "USER")
    @PostMapping("/sign-in")
    public R<SignInResultVO> signIn() {
        // 防重由三层兜底：显式查重 → 唯一键 → 乐观锁入账，见 PointsService.signIn()
        return R.ok(pointsService.signIn());
    }

    /** 当月签到日历：已签日期 + 连续天数 + 今日是否已签。 */
    @GetMapping("/sign-in/month")
    public R<SignInMonthVO> month() {
        // 位图优先：BITFIELD GET 一次取整月；位图 miss/脏则回源 DB 并按结果回填
        return R.ok(pointsService.month());
    }
}
