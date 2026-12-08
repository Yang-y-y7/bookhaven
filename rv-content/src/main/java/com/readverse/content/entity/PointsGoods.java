package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分商品实体（points_goods 表）。type 含 BOOK/CHAPTER 时兑换会发放对应阅读权益。
 */
@Data
@TableName("points_goods")
public class PointsGoods {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 商品名称 */
    private String name;
    /** 商品类型：BOOK / CHAPTER / COUPON 等 */
    private String type;
    /** 兑换所需积分 */
    private Integer pointsPrice;
    /** 库存（条件更新原子扣减） */
    private Integer stock;
    /** 状态：1=上架 */
    private Integer status;
    /** 扩展配置 JSON */
    private String configJson;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
