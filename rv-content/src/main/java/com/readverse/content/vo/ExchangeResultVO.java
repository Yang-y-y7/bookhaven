package com.readverse.content.vo;

/**
 * 兑换结果：订单号、兑换码、消耗积分、余额、状态。
 */
public record ExchangeResultVO(
        /** 本次兑换订单号 */
        String orderNo,
        /** 生成的兑换码（券码类商品） */
        String couponCode,
        /** 本次消耗积分 */
        int pointsCost,
        /** 兑换后剩余积分余额 */
        int balance,
        /** 订单状态：SUCCESS=兑换成功 */
        String status) {
}
