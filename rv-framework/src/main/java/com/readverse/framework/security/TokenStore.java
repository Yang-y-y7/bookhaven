package com.readverse.framework.security;

/**
 * 会话存储抽象：按 jti 保存/查询/删除登录用户快照。
 * Redis 实现（生产）与内存实现（本地演示/单测）按 rv.redis.enabled 切换。
 * 这是"JWT 可主动作废"的关键支撑——删掉 jti 即登出生效。
 */
public interface TokenStore {

    /** 保存会话快照，ttl 与对应 Token 有效期一致，到期自动清理。 */
    void save(String jti, LoginUser user, long ttlSeconds);

    /** 按 jti 查询会话，不存在或已过期返回 null。 */
    LoginUser get(String jti);

    /** 按 jti 删除会话（登出 / Refresh 轮换时调用）。 */
    void remove(String jti);
}
