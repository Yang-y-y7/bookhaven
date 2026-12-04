package com.readverse.crawl.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 书源-本地书籍映射实体（crawl_book_map 表）。(source_id, external_book_id) 唯一键是同步幂等的核心。
 */
@Data
@TableName("crawl_book_map")
public class CrawlBookMap {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 书源 ID */
    private Long sourceId;
    /** 外部书源的书籍标识 */
    private String externalBookId;
    /** 本地书籍 ID */
    private Long bookId;
    /** 最近同步时间 */
    private LocalDateTime lastSyncTime;
    private LocalDateTime createTime;
}
