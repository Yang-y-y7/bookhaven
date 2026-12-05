package com.readverse.content.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 订单号生成单元测试：只桩掉 Redis 客户端这一外部协作者，验证格式、键名与降级分支。
 *
 * <p>这里不验证 Redis 的 `INCR`/`EXPIRE` 语义（那是运行期事实），验证的是我们自己写的部分：
 * 日期前缀、6 位补零、key 形态、TTL 设置、异常与开关关闭时的回退格式。
 */
class OrderNoFactoryTest {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    private OrderNoFactory factory(boolean redisEnabled) {
        OrderNoFactory factory = new OrderNoFactory(redis);
        ReflectionTestUtils.setField(factory, "redisEnabled", redisEnabled);
        if (redisEnabled) {
            when(redis.opsForValue()).thenReturn(values);
        }
        return factory;
    }

    @Test
    void orderNoIsDatePrefixPlusSixDigitSequence() {
        when(values.increment(anyString())).thenReturn(7L);
        String today = LocalDate.now().format(DAY);

        String orderNo = factory(true).next();

        assertThat(orderNo).isEqualTo("RV" + today + "000007");
        // 键按日隔离，并设置 2 天过期（避免序列 key 永久驻留）
        verify(redis).expire("rv:order:seq:" + today, Duration.ofDays(2));
    }

    /** 单日超过 999999 单时序列自然变长，不能截断（截断等于重号）。 */
    @Test
    void sequenceLongerThanSixDigitsIsNotTruncated() {
        assertThat(OrderNoFactory.format(LocalDate.of(2026, 12, 5), 1234567))
                .isEqualTo("RV202612051234567");
    }

    @Test
    void sequenceFailureFallsBackToTimestampFormat() {
        when(values.increment(anyString())).thenThrow(new IllegalStateException("redis down"));

        String orderNo = factory(true).next();

        // 回退口径：RV + 13 位毫秒 + 4 位随机，共 19 字符
        assertThat(orderNo).matches("^RV\\d{17}$");
    }

    @Test
    void redisDisabledUsesFallbackWithoutTouchingRedis() {
        String orderNo = factory(false).next();

        assertThat(orderNo).matches("^RV\\d{17}$");
        verifyNoInteractions(redis);
    }

    @Test
    void fallbackSuffixIsZeroPadded() {
        assertThat(OrderNoFactory.fallback(1733452800000L, 42)).isEqualTo("RV17334528000000042");
    }
}
