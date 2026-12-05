package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 积分兑换请求体：goodsId + 幂等键 + 可选权益目标。
 */
public record ExchangeRequest(
        @NotNull(message = "商品不能为空") Long goodsId,
        Long targetId,
        @NotBlank(message = "幂等键不能为空")
        @Size(max = 64, message = "幂等键长度不能超过 64 字符")
        String idempotencyKey) {
}
