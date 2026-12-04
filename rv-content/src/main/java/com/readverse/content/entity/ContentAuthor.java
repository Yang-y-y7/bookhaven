package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 作者实体（content_author 表）。bookCount 为冗余计数，由 AuthorService 在书籍增删后刷新。
 */
@Data
@TableName("content_author")
public class ContentAuthor {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String avatar;
    private String intro;
    /** 审核状态：APPROVED=已通过 */
    private String status;
    /** 审核备注 */
    private String auditRemark;
    /** 作品数（冗余字段） */
    private Integer bookCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
