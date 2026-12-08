// 内容域服务包
package com.readverse.content.service;

import java.util.ArrayList;
import java.util.List;

/**
 * 签到月视图位图换算：天号 ⇄ 位偏移、BITFIELD 读回的位串 → 天号列表。
 *
 * <p><b>两套位序必须区分（运行期踩过）</b>：
 * <ul>
 *   <li>{@code SETBIT}/{@code GETBIT} 按偏移寻址，偏移 0 = 1 号，{@link #decode} 直接按
 *       "低位在前"解释这种位串；</li>
 *   <li>{@code BITFIELD GET uN 0} 返回的是<b>整数</b>，Redis 规定偏移 0 是该字段的
 *       <b>最高位</b>。把它直接喂给 {@link #decode} 会把 1..5 号解成 27..31 号
 *       （2026-12-05 运行期实测，CI 无 Redis 无法暴露）。必须先过 {@link #fromBitField}。</li>
 * </ul>
 */
public final class SignInBitmapCodec {

    // 私有构造器：禁止实例化
    private SignInBitmapCodec() {
    }

    /** 天号 → 位偏移（1 号 = 第 0 位）。 */
    public static int offsetOf(int dayOfMonth) {
        // 1 号映射到位 0
        return dayOfMonth - 1;
    }

    /**
     * BITFIELD 读回的整数 → 与 {@link #decode} 对齐的位串（偏移 0 落回最低位）。
     *
     * <p>Redis 的 {@code GET uN 0} 把偏移 0 当作字段最高位，因此整字段反转后右移
     * {@code 64 - N} 位即可得到"低位在前"的位串；多余的位被移出，不需要额外掩码。
     *
     * @param rawValue    {@code BITFIELD GET uN 0} 的返回值
     * @param daysInMonth 字段宽度 N（当月天数）
     */
    public static long fromBitField(long rawValue, int daysInMonth) {
        // 位反转后无符号右移，把最高位对齐回最低位
        return Long.reverse(rawValue) >>> (64 - daysInMonth);
    }

    /**
     * 位串 → 当月已签天号（升序）。
     *
     * @param bits        BITFIELD 读回的整月位串（无符号）
     * @param daysInMonth 当月天数；超出该范围的置位视为脏数据忽略（跨月残留/手写位）
     */
    public static List<Integer> decode(long bits, int daysInMonth) {
        // 结果容器（按遍历顺序天然升序）
        List<Integer> days = new ArrayList<>();
        // 只遍历当月有效天号，越界位（如 30 天月份的第 31 位）不参与
        for (int day = 1; day <= daysInMonth; day++) {
            // 对应位为 1 表示该天已签到
            if ((bits & (1L << offsetOf(day))) != 0L) {
                // 记录已签天号
                days.add(day);
            }
        }
        // 返回升序天号列表
        return days;
    }
}
