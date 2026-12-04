package com.readverse.framework.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发与解析服务（JJWT 0.12 API）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>载荷刻意极简——只放 userId（subject）、username、jti 与 token 类型，
 *       不携带角色权限，避免权限变更后旧 Token 仍持有过期授权；</li>
 *   <li>Access 与 Refresh 各自独立 jti，会话状态全部存 TokenStore，
 *       删除对应 jti 即实现登出/主动作废；</li>
 *   <li>type claim 区分 access/refresh，防止两类 Token 互相冒用。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class JwtService {

    private final JwtProperties properties;

    /** 签发结果：双 Token + 各自的 jti（供调用方写入 TokenStore）+ Access 有效期秒数 */
    public record TokenPair(String accessToken, String refreshToken, String accessJti, String refreshJti, long expiresIn) {
    }

    private SecretKey key() {
        // 用配置的密钥字符串生成 HMAC 签名密钥
        return Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    /** 签发 Access + Refresh Token 对，两个 Token 持有不同的 jti。 */
    public TokenPair createTokens(Long userId, String username) {
        // 分别生成独立的 jti，保证 Access 与 Refresh 可单独作废
        String accessJti = UUID.randomUUID().toString().replace("-", "");
        String refreshJti = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        // 用同一基准时间分别构造两种类型的 Token
        String accessToken = buildToken(userId, username, accessJti, "access", now, properties.getAccessTtlSeconds());
        String refreshToken = buildToken(userId, username, refreshJti, "refresh", now, properties.getRefreshTtlSeconds());
        // 返回双 Token、各自 jti 与 Access 有效期
        return new TokenPair(accessToken, refreshToken, accessJti, refreshJti, properties.getAccessTtlSeconds());
    }

    /** 构造并签名一个 JWT：jti + subject(userId) + username/type claim + 过期时间。 */
    private String buildToken(Long userId, String username, String jti, String type, Instant now, long ttlSeconds) {
        return Jwts.builder()
                .id(jti)
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("type", type)
                .issuer(properties.getIssuer())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key())
                .compact();
    }

    /** 验签并解析 Token，返回 Claims；签名不符/过期时抛出 JJWT 异常。 */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public String getType(Claims claims) {
        // 读取 token 类型 claim（access / refresh）
        return claims.get("type", String.class);
    }

    public Long getUserId(Claims claims) {
        // subject 存的是 userId 字符串，转回 Long
        return Long.valueOf(claims.getSubject());
    }

    public String getUsername(Claims claims) {
        // 读取载荷中的 username claim
        return claims.get("username", String.class);
    }

    public boolean isAccess(Claims claims) {
        // 判断是否为 access 类型 Token
        return "access".equals(getType(claims));
    }

    public boolean isRefresh(Claims claims) {
        // 判断是否为 refresh 类型 Token
        return "refresh".equals(getType(claims));
    }
}