package com.readverse.framework.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * JWT 认证过滤器：从 Authorization: Bearer 头解析 Access Token，
 * 校验签名与类型后到 TokenStore 查会话（顺带实现登出失效——jti 不存在即不认证），
 * 构造 Authentication 写入 SecurityContext。
 *
 * <p>任何解析失败都按匿名处理放行（由后续授权规则决定 401/403），
 * 请求结束后清理 SecurityContext，避免线程复用导致串号。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final TokenStore tokenStore;

    /** 逐请求执行 JWT 认证；只认 access 类型 Token，refresh 不能用于访问接口。 */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 读取请求头 Authorization，未携带或格式不符则跳过认证直接放行
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            // 去掉 "Bearer " 前缀，取出真正的 JWT 字符串
            String token = header.substring(7);
            try {
                // 验签 + 解析载荷；签名错误/过期会抛异常
                Claims claims = jwtService.parse(token);
                // 仅 access Token 可作为访问凭证
                if (jwtService.isAccess(claims)) {
                    // 用 jti 查会话；查不到说明已登出/被撤销，保持匿名
                    LoginUser user = tokenStore.get(claims.getId());
                    if (user != null) {
                        // 用登录快照 + 其权限构造 Spring Security 认证对象
                        UsernamePasswordAuthenticationToken authentication =
                                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
                        // 记录来源 IP，便于审计/日志
                        authentication.setDetails(request.getRemoteAddr());
                        // 写入 SecurityContext，后续授权规则读取该登录身份
                        SecurityContextHolder.getContext().setAuthentication(authentication);
                    }
                }
            } catch (Exception e) {
                // 签名错误、过期等一律按匿名继续，不中断请求链
                log.debug("JWT 校验失败: {}", e.getMessage());
            }
        }
        try {
            // 放行请求，交给后续过滤器链处理
            chain.doFilter(request, response);
        } finally {
            // 请求结束清理上下文，防止 Tomcat 线程池复用导致身份串号
            SecurityContextHolder.clearContext();
        }
    }
}