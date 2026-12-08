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
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 作者名称 */
    private String name;
    /** 作者头像 URL */
    private String avatar;
    /** 作者简介 */
    private String intro;
    /** 审核状态：APPROVED=已通过，REJECTED=已驳回 */
    private String status;
    /** 审核备注 */
    private String auditRemark;
    /** 作品数（冗余字段） */
    private Integer bookCount;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 软删标记 */
    private Integer deleted;
}
