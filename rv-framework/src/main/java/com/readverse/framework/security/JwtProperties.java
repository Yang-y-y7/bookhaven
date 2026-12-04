package com.readverse.framework.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** JWT 配置项（rv.jwt 前缀）：签名密钥与双 Token 有效期。 */
@Data
@Component
@ConfigurationProperties(prefix = "rv.jwt")
public class JwtProperties {
    /** HMAC-SHA 签名密钥（HS256 要求 ≥ 256 bit） */
    private String secret;
    /** Access Token 有效期（秒），默认 30 分钟 */
    private long accessTtlSeconds = 1800;
    /** Refresh Token 有效期（秒），默认 7 天 */
    private long refreshTtlSeconds = 604800;
    /** 签发方标识，写入 iss claim */
    private String issuer = "readverse";
}
