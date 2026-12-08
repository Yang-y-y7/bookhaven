package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 阅读权益实体（reader_entitlement 表）：单章或整书的解锁凭证，兑换 VIP 商品时发放。
 */
@Data
@TableName("reader_entitlement")
public class ReaderEntitlement {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 权益所属用户 ID */
    private Long userId;
    /** 权益对象类型：BOOK / CHAPTER */
    private String targetType;
    /** 权益对象 ID */
    private Long targetId;
    /** 权益来源：EXCHANGE 兑换 */
    private String source;
    /** 过期时间（null 为永久） */
    private LocalDateTime expireTime;
    /** 状态：1=有效 */
    private Integer status;
    /** 发放时间 */
    private LocalDateTime createTime;
}
