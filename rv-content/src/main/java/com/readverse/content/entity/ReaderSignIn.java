package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 签到实体（reader_sign_in 表）。(user_id, sign_date) 唯一键是防重签到的最终防线。
 */
@Data
@TableName("reader_sign_in")
public class ReaderSignIn {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 签到用户 ID */
    private Long userId;
    /** 签到日期 */
    private LocalDate signDate;
    /** 连续签到天数 */
    private Integer continuousDays;
    /** 本次签到奖励积分 */
    private Integer rewardPoints;
    /** 签到时间 */
    private LocalDateTime createTime;
}
