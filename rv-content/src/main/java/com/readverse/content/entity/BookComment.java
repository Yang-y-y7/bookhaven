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
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 发表用户 ID */
    private Long userId;
    /** 所属书籍 ID */
    private Long bookId;
    /** 关联章节 ID，null 表示针对整本书的书评 */
    private Long chapterId;
    /** 父评论 ID，0 为顶层评论 */
    private Long parentId;
    /** 所属顶层评论 ID，0 为顶层评论（楼中楼归组键） */
    private Long rootId;
    /** 评论正文，最长 1000 字符 */
    private String content;
    /** 点赞数 */
    private Integer likeCount;
    /** 状态：1=正常可见，0=已隐藏（管理端治理动作） */
    private Integer status;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 软删标记：0=正常，1=已删除 */
    private Integer deleted;
}
