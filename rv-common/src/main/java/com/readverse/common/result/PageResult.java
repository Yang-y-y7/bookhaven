package com.readverse.common.result;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

/**
 * 统一分页结果：记录列表 + 总数 + 当前页 + 页大小。
 * 提供从 MyBatis-Plus IPage 与手工构造两个入口的工厂方法。
 */
public record PageResult<T>(List<T> records, long total, long current, long size) {

    /** 直接由 MyBatis-Plus 分页对象转换（记录类型相同时）。 */
    public static <T> PageResult<T> of(IPage<T> page) {
        return new PageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    /** 手工构造（记录为 VO 转换后的列表时使用）。 */
    public static <T> PageResult<T> of(List<T> records, long total, long current, long size) {
        return new PageResult<>(records, total, current, size);
    }

    /** 空结果快捷构造。 */
    public static <T> PageResult<T> empty(long current, long size) {
        return new PageResult<>(List.of(), 0, current, size);
    }
}
