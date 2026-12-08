package com.readverse.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 积分商品新增 / 更新请求体。
 */
public record GoodsSaveRequest(
        /** 商品名称 */
        @NotBlank(message = "商品名称不能为空") String name,
        /** 商品类型：BOOK / CHAPTER / COUPON 等 */
        @NotBlank(message = "商品类型不能为空") String type,
        /** 兑换所需积分 */
        @NotNull(message = "积分价格不能为空") Integer pointsPrice,
        /** 可售库存 */
        @NotNull(message = "库存不能为空") Integer stock,
        /** 状态：1=上架，0=下架 */
        Integer status,
        /** 扩展配置 JSON */
        String configJson) {
}
