package com.readverse.content.vo;

/**
 * 趋势图数据点：日期 + 数量。
 */
public record TrendPointVO(
        /** 日期，格式 yyyy-MM-dd */
        String date,
        /** 当日数量（缺数据的天补零） */
        long value) {
}
