package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分流水实体（reader_points_log 表）：积分变动的唯一事实来源，每笔含变动前后余额可追溯。
 */
@Data
@TableName("reader_points_log")
public class ReaderPointsLog {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 流水所属用户 ID */
    private Long userId;
    /** 变动数额（正得负扣） */
    private Integer changeAmount;
    /** 变动后余额 */
    private Integer balanceAfter;
    /** 业务类型：SIGN_IN / EXCHANGE 等 */
    private String bizType;
    /** 关联业务 ID */
    private Long bizId;
    /** 备注 */
    private String remark;
    /** 变动时间 */
    private LocalDateTime createTime;
}
