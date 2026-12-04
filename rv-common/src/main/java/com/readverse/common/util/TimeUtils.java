package com.readverse.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 时间工具类：统一的时间格式化常量与"当前时间文本"快捷方法。
 */
public final class TimeUtils {

    /** 日期时间格式：yyyy-MM-dd HH:mm:ss */
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 日期格式：yyyy-MM-dd */
    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private TimeUtils() {
    }

    /** 当前时间的格式化文本。 */
    public static String nowText() {
        return LocalDateTime.now().format(DATE_TIME);
    }
}
