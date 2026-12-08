package com.readverse.content.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 敏感词实体（content_sensitive_word 表）。
 * 词库启用词集合驱动 DFA 扫描器构建，变更后由服务整体重建。
 */
@Data
@TableName("content_sensitive_word")
public class ContentSensitiveWord {
    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 敏感词本体（唯一键） */
    private String word;
    /** 启停：1=启用（参与扫描），0=停用 */
    private Integer enabled;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
