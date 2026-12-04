package com.readverse.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统用户实体（sys_user 表）。
 * 密码为 BCrypt 密文；删除采用 deleted 软删标记。
 */
@Data
@TableName("sys_user")
public class SysUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    /** BCrypt 加密后的密码 */
    private String password;
    private String nickname;
    private String avatar;
    private String email;
    private String phone;
    /** 账号状态：1=启用，0=禁用 */
    private Integer status;
    /** 最近登录时间 */
    private LocalDateTime lastLoginTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 软删标记：0=正常，1=已删除 */
    private Integer deleted;
}
