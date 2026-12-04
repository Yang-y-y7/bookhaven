package com.readverse.framework.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存会话存储实现（rv.redis.enabled=false 时的降级兜底）。
 * 仅用于无 Redis 的本地演示与单元测试：ConcurrentHashMap + 惰性过期判断，
 * 多实例部署时会话不共享，不具备生产可用性。
 */
@Component
@ConditionalOnProperty(name = "rv.redis.enabled", havingValue = "false")
public class InMemoryTokenStore implements TokenStore {

    /** 会话条目：用户快照 + 过期时间戳。 */
    private record Entry(LoginUser user, long expireAt) {
    }

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    @Override
    public void save(String jti, LoginUser user, long ttlSeconds) {
        // 存快照 + 绝对过期时间戳，与 Redis 版 TTL 语义对齐
        store.put(jti, new Entry(user, System.currentTimeMillis() + ttlSeconds * 1000));
    }

    @Override
    public LoginUser get(String jti) {
        Entry entry = store.get(jti);
        if (entry == null) {
            return null;
        }
        // 惰性过期：读取时发现过期顺手删除，省掉后台清理线程
        if (entry.expireAt() < System.currentTimeMillis()) {
            store.remove(jti);
            return null;
        }
        return entry.user();
    }

    @Override
    public void remove(String jti) {
        // 登出/Token 轮换时删除
        store.remove(jti);
    }
}
