package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书评实体（book_comment 表）。删除为软删（deleted 标记），支持 parentId 楼中楼结构。
 */
@Data
@TableName("book_comment")
public class BookComment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long bookId;
    private Long chapterId;
    /** 父评论 ID，0 为顶层评论 */
    private Long parentId;
    /** 所属顶层评论 ID，0 为顶层评论（楼中楼归组键） */
    private Long rootId;
    private String content;
    /** 点赞数 */
    private Integer likeCount;
    /** 审核状态：1=正常 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 软删标记：0=正常，1=已删除 */
    private Integer deleted;
}
