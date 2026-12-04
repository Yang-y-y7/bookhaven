package com.readverse.content.vo;

/**
 * 兑换结果：订单号、兑换码、消耗积分、余额、状态。
 */
public record ExchangeResultVO(
        String orderNo,
        String couponCode,
        int pointsCost,
        int balance,
        String status) {
}
