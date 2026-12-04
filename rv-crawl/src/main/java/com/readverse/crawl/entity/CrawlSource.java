package com.readverse.crawl.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书源实体（crawl_source 表）。当前仅内置 MOCK 类型示例源，结构上支持扩展真实站点适配器。
 */
@Data
@TableName("crawl_source")
public class CrawlSource {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 书源名称（唯一） */
    private String name;
    /** 书源类型：MOCK 示例源 */
    private String sourceType;
    /** 站点基础地址（MOCK 源为空） */
    private String baseUrl;
    /** 书源扩展配置 JSON */
    private String configJson;
    /** 状态：1=启用，0=停用 */
    private Integer status;
    /** 最近一次同步时间 */
    private LocalDateTime lastSyncTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
