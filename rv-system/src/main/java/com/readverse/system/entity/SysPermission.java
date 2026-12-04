package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 权限实体（sys_permission 表）。
 * 同时承载两类数据：type=MENU 的菜单节点（驱动前端动态菜单/路由）
 * 与纯权限点（供 @PreAuthorize 与按钮级权限校验）。
 */
@Data
@TableName("sys_permission")
public class SysPermission {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 父节点 ID，0 或 null 表示根节点 */
    private Long parentId;
    /** 唯一编码：菜单编码或权限点编码（如 system:user:edit） */
    private String code;
    private String name;
    /** 类型：MENU=菜单，其他为权限点 */
    private String type;
    /** 前端路由路径（仅菜单） */
    private String path;
    /** 前端组件路径（仅菜单） */
    private String component;
    /** 菜单图标 */
    private String icon;
    private Integer sort;
    /** 菜单是否可见 */
    private Boolean visible;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
