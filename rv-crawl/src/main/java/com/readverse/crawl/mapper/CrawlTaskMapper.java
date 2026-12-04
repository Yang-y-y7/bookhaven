package com.readverse.crawl.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.crawl.entity.CrawlTask;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** CrawlTask 表 Mapper（MyBatis-Plus BaseMapper）。 */
public interface CrawlTaskMapper extends BaseMapper<CrawlTask> {
}
