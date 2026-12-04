package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.BookComment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** BookComment 表 Mapper（MyBatis-Plus BaseMapper）。 */
public interface BookCommentMapper extends BaseMapper<BookComment> {
}
