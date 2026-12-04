package com.readverse.framework.lock;

import com.readverse.common.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 基于 Redisson 的分布式锁实现。
 *
 * <p>使用 tryLock(wait, lease) 双参数版本：等待超时快速失败返回"系统繁忙"，
 * lease 到期自动释放防止死锁；解锁前校验 isHeldByCurrentThread，
 * 避免锁已过期被他人持有时误删（即 fencing 思路的简化实现）。
 * Redisson 未装配时（rv.redis.enabled=false）降级为 JVM 内 ReentrantLock。
 */
@Slf4j
@Service
public class RedissonLockService implements DistributedLock {

    private final RedissonClient redisson;
    /** 本地降级锁池：key → ReentrantLock */
    private final Map<String, ReentrantLock> localLocks = new ConcurrentHashMap<>();

    public RedissonLockService(ObjectProvider<RedissonClient> redissonProvider) {
        // ObjectProvider 注入：Redis 未启用时容器中无 RedissonClient Bean，此处得到 null
        this.redisson = redissonProvider.getIfAvailable();
    }

    /** 加锁执行业务；统一加 rv:lock: 前缀避免与其他 Redis 数据冲突。 */
    @Override
    public <T> T execute(String key, long waitSeconds, long leaseSeconds, Supplier<T> action) {
        // Redisson 未装配（无 Redis 模式）时降级 JVM 锁
        if (redisson == null) {
            return local(key, action);
        }
        RLock lock = redisson.getLock("rv:lock:" + key);
        boolean acquired = false;
        try {
            // 双参数 tryLock：等 waitSeconds 秒拿锁；持锁 leaseSeconds 秒后自动释放防死锁
            acquired = lock.tryLock(waitSeconds, leaseSeconds, TimeUnit.SECONDS);
            if (!acquired) {
                // 等待超时快速失败，调用方收到明确的"系统繁忙"
                throw new BizException("系统繁忙，请稍后重试");
            }
            return action.get();
        } catch (InterruptedException e) {
            // 恢复中断标记，不吞掉中断信号
            Thread.currentThread().interrupt();
            throw new BizException("获取锁被中断");
        } finally {
            // 只解锁自己当前持有的锁，防止锁过期后误删他人的锁
            if (acquired && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /** 本地降级：单机部署 / 无 Redis 时用 JVM 锁保证互斥语义。 */
    private <T> T local(String key, Supplier<T> action) {
        ReentrantLock lock = localLocks.computeIfAbsent(key, k -> new ReentrantLock());
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }
}
