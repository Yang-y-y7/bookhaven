package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 角色实体（sys_role 表）。
 * 内置 ADMIN / OPERATOR / READER 三个种子角色，ADMIN 受代码级保护不可删改。
 */
@Data
@TableName("sys_role")
public class SysRole {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 角色编码（唯一），如 ADMIN */
    private String code;
    /** 角色显示名 */
    private String name;
    private String description;
    private Integer status;
    /** 排序权重，越小越靠前 */
    private Integer sort;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
