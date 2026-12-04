package com.readverse.content.vo;

/**
 * 趋势图数据点：日期 + 数量。
 */
public record TrendPointVO(
        String date,
        long value) {
}
