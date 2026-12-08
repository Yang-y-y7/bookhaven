package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分兑换订单实体（points_exchange_order 表）。idempotencyKey 唯一，支撑兑换接口幂等重放。
 */
@Data
@TableName("points_exchange_order")
public class PointsExchangeOrder {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 订单号（时间戳 + 随机数） */
    private String orderNo;
    /** 兑换用户 ID */
    private Long userId;
    /** 被兑换商品 ID */
    private Long goodsId;
    /** 消耗积分 */
    private Integer pointsCost;
    /** 订单状态：SUCCESS=兑换成功 */
    private String status;
    /** 生成的兑换码 */
    private String couponCode;
    /** 幂等键：同键重复请求返回原订单 */
    private String idempotencyKey;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
