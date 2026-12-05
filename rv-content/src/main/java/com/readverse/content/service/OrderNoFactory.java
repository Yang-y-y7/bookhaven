package com.readverse.content.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 兑换订单号生成器：Redis 每日自增序列，Redis 不可用时回退时间戳方案。
 *
 * <p>为什么不再用"时间戳 + 4 位随机"：同一毫秒内两次兑换有 1/9000 概率撞号，
 * 撞上就撞 `uk_order_no` 直接整单 500（对读者表现为"兑换失败"）。Redis 日序列把
 * 唯一性交给 `INCR` 的原子性，且订单号自带日期，人工排查不用反解时间戳。
 *
 * <p>降级口径：Redis 关闭或 `INCR` 异常时回退旧格式（时间戳 + 4 位随机），
 * 兑换流程不因订单号生成失败而中断——`uk_order_no` 仍是最后防线。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderNoFactory {

    /** 订单号日期段格式：yyyyMMdd。 */
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    /** 日序列键前缀：rv:order:seq:{yyyyMMdd}。 */
    private static final String SEQ_KEY_PREFIX = "rv:order:seq:";
    /** 序列键存活 2 天：只服务当天与跨零点后的零星补偿，过期后从 1 重新计数。 */
    private static final Duration SEQ_TTL = Duration.ofDays(2);

    private final StringRedisTemplate redis;

    @Value("${rv.redis.enabled:true}")
    private boolean redisEnabled;

    /** 生成订单号：Redis 正常走日序列，异常/关闭回退时间戳 + 随机。 */
    public String next() {
        LocalDate today = LocalDate.now();
        if (redisEnabled) {
            String key = SEQ_KEY_PREFIX + today.format(DAY);
            try {
                Long seq = redis.opsForValue().increment(key);
                // INCR 与 EXPIRE 非原子：这里选"每次无条件续期"——即使某次 EXPIRE 失败，
                // 下一次下单会重设 TTL（失败自愈）；代价是键存活随最后一次下单顺延，
                // 最晚 2 天后回收，不会永久驻留。
                redis.expire(key, SEQ_TTL);
                if (seq != null && seq > 0) {
                    return format(today, seq);
                }
                log.warn("Order no sequence returned {}, fallback to timestamp", seq);
            } catch (Exception e) {
                log.warn("Order no sequence failed, fallback to timestamp: {}", e.getMessage());
            }
        }
        return fallback(System.currentTimeMillis(), ThreadLocalRandom.current().nextInt(1000, 10000));
    }

    /**
     * 新格式：`RV` + yyyyMMdd + 至少 6 位当日序列，如 RV20261205000123。
     *
     * <p>当日序列超过 6 位（> 999999 单）时自然变长而不是截断——截断就等于重号。
     */
    public static String format(LocalDate day, long sequence) {
        return "RV" + day.format(DAY) + String.format("%06d", sequence);
    }

    /** 回退格式（历史口径）：`RV` + 13 位毫秒 + 4 位随机。 */
    public static String fallback(long epochMillis, int suffix) {
        return "RV" + epochMillis + String.format("%04d", suffix);
    }
}
