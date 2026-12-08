package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评论点赞记录（comment_like 表）。
 * (user_id, comment_id) 唯一键防重复点赞；取消点赞删记录。
 */
@Data
@TableName("comment_like")
public class CommentLike {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 点赞用户 ID */
    private Long userId;
    /** 被点赞评论 ID */
    private Long commentId;
    /** 点赞时间 */
    private LocalDateTime createTime;
}
