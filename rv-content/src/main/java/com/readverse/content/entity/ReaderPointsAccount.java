package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分账户实体（reader_points_account 表）。version 乐观锁防并发超扣；余额以流水表为事实来源可对账。
 */
@Data
@TableName("reader_points_account")
public class ReaderPointsAccount {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    /** 当前余额（投影，可由流水核对） */
    private Integer balance;
    /** 累计获得 */
    private Integer totalEarned;
    /** 累计消费 */
    private Integer totalSpent;
    /** 乐观锁版本号 */
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
