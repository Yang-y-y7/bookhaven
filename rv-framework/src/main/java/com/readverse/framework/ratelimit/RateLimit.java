package com.readverse.framework.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口限流注解：标注在 Controller/Service 方法上，由 {@link RateLimitAspect} 拦截执行。
 * 底层为 Redis Lua 令牌桶（Redis 不可用时降级为本地窗口计数）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /** 限流 key，支持 SpEL 引用方法参数（如 "#bookId"）；为空时用"类名:方法名"。 */
    String key() default "";

    /** 令牌桶容量 / 窗口内允许的请求数，默认 100。 */
    int permits() default 100;

    /** 令牌补充周期（秒），与 permits 共同决定速率，默认 1 秒。 */
    int windowSeconds() default 1;

    /** 限流维度：IP（默认）/ USER / GLOBAL。 */
    String dimension() default "IP";

    /** 超限提示文案；为空时使用统一错误码 TOO_MANY_REQUESTS 的默认消息。 */
    String message() default "";
}
