package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 积分兑换请求体：goodsId + 幂等键 + 可选权益目标。
 */
public record ExchangeRequest(
        /** 待兑换商品 ID */
        @NotNull(message = "商品不能为空") Long goodsId,
        /** 权益目标 ID：BOOK/CHAPTER 类商品必填（书籍 ID 或章节 ID），券码类商品可空 */
        Long targetId,
        /** 幂等键：同用户同键重复请求返回原订单 */
        @NotBlank(message = "幂等键不能为空")
        @Size(max = 64, message = "幂等键长度不能超过 64 字符")
        String idempotencyKey) {
}
