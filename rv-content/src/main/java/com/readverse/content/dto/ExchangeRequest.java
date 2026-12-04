package com.readverse.content.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 积分兑换请求体：goodsId + 幂等键 + 可选权益目标。
 */
public record ExchangeRequest(
        @NotNull(message = "商品不能为空") Long goodsId,
        Long targetId,
        String idempotencyKey) {
}
