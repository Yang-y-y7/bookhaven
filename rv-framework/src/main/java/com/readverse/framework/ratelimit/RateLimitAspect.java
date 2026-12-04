package com.readverse.framework.ratelimit;

import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.framework.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 限流切面：拦截标注 {@link RateLimit} 的方法，执行分布式令牌桶判定。
 *
 * <p>实现要点：
 * <ul>
 *   <li>令牌桶状态（剩余令牌数 + 上次补充时间）存 Redis Hash，
 *       "读状态 → 按时间差补币 → 判定扣减 → 回写"整段封装在 Lua 脚本中原子执行，
 *       避免并发请求下的读改写竞态；</li>
 *   <li>key 支持 SpEL 动态取方法参数，维度支持 IP / USER / GLOBAL；</li>
 *   <li>Redis 异常时降级为本地窗口计数，保证限流能力不因中间件故障而完全失效；</li>
 *   <li>切面优先级设为最高级 + 10，先于大多数其他切面执行，被限流请求不进入业务逻辑。</li>
 * </ul>
 */
@Slf4j
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitAspect {

    /**
     * 令牌桶 Lua 脚本：
     * HMGET 读取 tokens/ts → 按距上次的时长补充令牌（不超过容量）→
     * 有余量则扣 1 并返回 1（放行），否则返回 0 → HSET 回写状态并 EXPIRE。
     */
    private static final String LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local rate = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])
            local ttl = tonumber(ARGV[4])
            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then tokens = capacity end
            if ts == nil then ts = now end
            local delta = math.max(0, now - ts)
            tokens = math.min(capacity, tokens + delta * rate)
            local allowed = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            end
            redis.call('HSET', key, 'tokens', tokens, 'ts', now)
            redis.call('EXPIRE', key, ttl)
            return allowed
            """;

    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final boolean redisEnabled;
    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>(LUA, Long.class);
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer discoverer = new DefaultParameterNameDiscoverer();
    private final Map<String, Window> localWindows = new ConcurrentHashMap<>();

    public RateLimitAspect(StringRedisTemplate redis,
                           @Value("${rv.rate-limit.enabled:true}") boolean enabled,
                           @Value("${rv.redis.enabled:true}") boolean redisEnabled) {
        this.redis = redis;
        this.enabled = enabled;
        this.redisEnabled = redisEnabled;
    }

    /** 环绕通知：命中注解即执行限流判定，超限抛出 TOO_MANY_REQUESTS 业务异常。 */
    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint point, RateLimit rateLimit) throws Throwable {
        // 总开关关闭时直接放行，限流不生效
        if (!enabled) {
            return point.proceed();
        }
        // key 形如 "ip:1.2.3.4:book:123"，同一维度同一资源共享一个令牌桶
        String key = buildKey(point, rateLimit);
        // 双通道：Redis 正常走分布式令牌桶，Redis 关闭/故障走本地窗口
        boolean allowed = redisEnabled ? tryRedis(key, rateLimit) : tryLocal(key, rateLimit);
        if (!allowed) {
            // 超限：优先用注解上的自定义文案，否则用统一错误码默认消息
            String message = StringUtils.hasText(rateLimit.message()) ? rateLimit.message() : ErrorCode.TOO_MANY_REQUESTS.getMessage();
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, message);
        }
        return point.proceed();
    }

    /** Redis 令牌桶判定：permits/windowSeconds 换算成补币速率传给 Lua 脚本。 */
    private boolean tryRedis(String key, RateLimit rateLimit) {
        try {
            double now = System.currentTimeMillis() / 1000.0;
            // 速率 = 容量 / 周期（个/秒），Lua 内按时间差线性补币
            double rate = (double) rateLimit.permits() / Math.max(1, rateLimit.windowSeconds());
            Long result = redis.execute(script, List.of("rv:rl:" + key),
                    String.valueOf(rateLimit.permits()),
                    String.valueOf(rate),
                    String.valueOf(now),
                    // key 过期时间取窗口的 2 倍且不少于 60s，兼顾状态保留与内存回收
                    String.valueOf(Math.max(60, rateLimit.windowSeconds() * 2L)));
            return result != null && result == 1L;
        } catch (Exception e) {
            // Redis 故障降级：本地窗口计数继续提供限流保护
            log.warn("Redis rate limit failed, fallback to local: {}", e.getMessage());
            return tryLocal(key, rateLimit);
        }
    }

    /** 本地降级限流：固定窗口计数器（ConcurrentHashMap + compute 原子更新）。 */
    private boolean tryLocal(String key, RateLimit rateLimit) {
        long now = System.currentTimeMillis();
        long windowMillis = Math.max(1, rateLimit.windowSeconds()) * 1000L;
        // compute 原子更新：窗口过期则重置计数，否则在原窗口上累加
        Window window = localWindows.compute(key, (k, old) -> {
            if (old == null || old.resetAt <= now) {
                // 新窗口：从当前时间起算，计数置 1
                return new Window(now + windowMillis, 1);
            }
            // 窗口未过期：沿用原重置时间，计数累加
            return new Window(old.resetAt, old.count + 1);
        });
        // 超出容量即拒绝；窗口滚动后计数自然归零
        return window.count <= rateLimit.permits();
    }

    /**
     * 构建限流 key：SpEL 解析业务 key（可引用方法参数）→
     * 拼接维度前缀（ip:/u:/global:），最终形如 "ip:1.2.3.4:getChapter:123"。
     */
    private String buildKey(ProceedingJoinPoint point, RateLimit rateLimit) {
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();
        String businessKey = rateLimit.key();
        if (StringUtils.hasText(businessKey)) {
            try {
                // 构造带方法参数的 SpEL 上下文，支持 "#id" 这类参数引用
                MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(
                        null, method, point.getArgs(), discoverer);
                Object value = parser.parseExpression(businessKey).getValue(context);
                if (value != null) {
                    // 解析成功用求值结果作为业务 key
                    businessKey = String.valueOf(value);
                }
            } catch (Exception e) {
                // SpEL 解析失败降级为方法签名 key，限流不因配置错误而失效
                log.debug("Rate limit key parse failed: {}", e.getMessage());
            }
        }
        if (!StringUtils.hasText(businessKey)) {
            // 未配置 key：退化为"类名:方法名"，同一方法共享一个桶
            businessKey = method.getDeclaringClass().getSimpleName() + ":" + method.getName();
        }
        // 维度前缀：USER 用登录 ID（未登录归为 anonymous），GLOBAL 全局一个桶，默认按 IP
        String dimension = switch (rateLimit.dimension().toUpperCase()) {
            case "USER" -> "u:" + (SecurityUtils.getUserIdOrNull() == null ? "anonymous" : SecurityUtils.getUserIdOrNull());
            case "GLOBAL" -> "global";
            default -> "ip:" + clientIp();
        };
        return dimension + ":" + businessKey;
    }

    /** 取客户端真实 IP：优先 X-Forwarded-For 首段（经 Nginx 反代场景），回退 remoteAddr。 */
    private String clientIp() {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return "unknown";
        }
        HttpServletRequest request = attributes.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /** 本地窗口计数状态：重置时间 + 当前计数。 */
    private record Window(long resetAt, int count) {
    }
}
