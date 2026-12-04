package com.readverse.framework.lock;

import java.util.function.Supplier;

/**
 * 分布式锁统一抽象：业务只依赖此接口，实现可替换（当前为 Redisson）。
 * Redis 不可用时实现方应自动降级为 JVM 本地锁，保证单机场景可用。
 */
public interface DistributedLock {

    /**
     * 以指定 key 加锁执行业务动作。
     *
     * @param key         锁 key（业务语义，如 "rating:aggregate:{bookId}"）
     * @param waitSeconds 最长等待获取锁时间（秒）
     * @param leaseSeconds 锁自动释放时间（秒），防止持有方宕机造成死锁
     * @param action      持锁期间执行的动作
     * @return action 的返回值
     * @throws com.readverse.common.exception.BizException 等待超时未获取到锁
     */
    <T> T execute(String key, long waitSeconds, long leaseSeconds, Supplier<T> action);
}
