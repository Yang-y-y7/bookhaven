package com.readverse.content.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 签到月视图位图编解码纯函数测试。
 *
 * <p>为什么单独测这一层：`BITFIELD GET` 的位序（低位=1 号）与"天号溢出"是最容易写错、
 * 又最难在 CI 里发现的两处——HTTP 层拿不到 Redis，只能等运行期。把换算抽成纯函数后，
 * 位序与越界规则可以在 CI 里钉死；真实 Redis 的 BITFIELD 语义仍归 09 运行期验证。
 */
class SignInBitmapCodecTest {

    @Test
    void emptyBitmapDecodesToNoDays() {
        assertThat(SignInBitmapCodec.decode(0L, 31)).isEmpty();
    }

    @Test
    void lowBitIsDayOneAndHighBitIsLastDay() {
        long bits = (1L << SignInBitmapCodec.offsetOf(1))
                | (1L << SignInBitmapCodec.offsetOf(5))
                | (1L << SignInBitmapCodec.offsetOf(31));

        assertThat(SignInBitmapCodec.decode(bits, 31)).containsExactly(1, 5, 31);
    }

    @Test
    void allDaysSetDecodesInAscendingOrder() {
        long bits = 0L;
        for (int day = 1; day <= 30; day++) {
            bits |= 1L << SignInBitmapCodec.offsetOf(day);
        }

        assertThat(SignInBitmapCodec.decode(bits, 30)).hasSize(30).startsWith(1).endsWith(30);
    }

    /** 30 天的月份里第 31 位属于脏数据（跨月残留/手写位），必须忽略而不是当成第 31 天。 */
    @Test
    void bitsBeyondMonthLengthAreIgnored() {
        long bits = (1L << SignInBitmapCodec.offsetOf(1)) | (1L << SignInBitmapCodec.offsetOf(31));

        assertThat(SignInBitmapCodec.decode(bits, 30)).containsExactly(1);
        // 2 月 28 天：29 号位同样越界
        assertThat(SignInBitmapCodec.decode(1L << SignInBitmapCodec.offsetOf(29), 28)).isEmpty();
    }

    @Test
    void offsetIsDayMinusOne() {
        assertThat(SignInBitmapCodec.offsetOf(1)).isZero();
        assertThat(SignInBitmapCodec.offsetOf(28)).isEqualTo(27);
    }

    /**
     * BITFIELD 的位序与 GETBIT 相反：`GET uN 0` 返回的整数里，**偏移 0 是最高位**。
     * 运行期实测（2026-12-05，真实 Redis）：1..5 号置位后 `decode` 直接解出 27..31 号，
     * 月视图整体错位、`signedToday` 为 false——纯函数层必须先把位序摆正。
     */
    @Test
    void bitFieldValueIsConvertedToLowBitFirst() {
        // 偏移 0..4（=1..5 号）置位：在 31 位字段里是最高 5 位
        long raw = 0L;
        for (int day = 1; day <= 5; day++) {
            raw |= 1L << (31 - day);
        }

        long bits = SignInBitmapCodec.fromBitField(raw, 31);

        assertThat(SignInBitmapCodec.decode(bits, 31)).containsExactly(1, 2, 3, 4, 5);
    }

    /** 偏移 0（=1 号）在 BITFIELD 里是字段最高位，换算后必须落回最低位。 */
    @Test
    void bitFieldOffsetZeroMapsToFirstDay() {
        long bits = SignInBitmapCodec.fromBitField(1L << 30, 31);

        assertThat(bits).isEqualTo(1L);
        assertThat(SignInBitmapCodec.decode(bits, 31)).containsExactly(1);
    }

    /** 偏移 30（=当月最后一天）在 BITFIELD 里是字段最低位。 */
    @Test
    void bitFieldLastDayMapsToHighestBitOfField() {
        long bits = SignInBitmapCodec.fromBitField(1L, 31);

        assertThat(SignInBitmapCodec.decode(bits, 31)).containsExactly(31);
    }

    /** 28 天月份：偏移 0 与 27 置位 → 1 号与 28 号，且不越界。 */
    @Test
    void bitFieldConversionRespectsMonthLength() {
        long raw = (1L << 27) | 1L;

        assertThat(SignInBitmapCodec.decode(SignInBitmapCodec.fromBitField(raw, 28), 28))
                .containsExactly(1, 28);
    }
}
