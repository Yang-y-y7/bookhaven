package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息消费幂等记录（msg_consume_log 表）。
 * (msg_id, consumer) 唯一键防重复消费：插入冲突 = 该消息已被该消费者处理过。
 * 仅用于低频通知链路，禁用于高频统计链路（每事件一次 DB 写不可接受）。
 */
@Data
@TableName("msg_consume_log")
public class MsgConsumeLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 领域事件 ID（DomainEvent.eventId） */
    private String msgId;
    /** 消费者标识（Handler 类名） */
    private String consumer;
    /** 消费结果：SUCCESS / FAILED */
    private String status;
    private LocalDateTime createTime;
}
