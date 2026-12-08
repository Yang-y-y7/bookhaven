package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书籍分类实体（content_category 表），支持 parentId 树形结构。
 */
@Data
@TableName("content_category")
public class ContentCategory {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 父分类 ID，0 为顶级 */
    private Long parentId;
    /** 分类名称 */
    private String name;
    /** 分类编码（唯一） */
    private String code;
    /** 排序权重 */
    private Integer sort;
    /** 分类图标 URL */
    private String icon;
    /** 状态：1=启用 */
    private Integer status;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
