package com.readverse.framework.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 链路追踪过滤器：优先透传上游 X-Trace-Id，否则生成 16 位短 ID；
 * 写入 MDC 供日志模板输出，并回写到响应头方便前端关联排查。
 * 全过滤器链中优先级最高（HIGHEST_PRECEDENCE），保证后续所有日志都带 traceId。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** 注入/生成 traceId → MDC + 响应头，请求结束清理 MDC 防止线程复用串号。 */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 优先透传上游（网关/前端）带来的 traceId，保证跨服务链路串得起来
        String traceId = request.getHeader("X-Trace-Id");
        if (!StringUtils.hasText(traceId)) {
            // 无上游 ID 时生成 16 位短 ID：够长不碰撞，日志里又不占宽度
            traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        // 写入 MDC：日志模板 %{X{traceId}} 自动输出，本请求内所有日志都带
        MDC.put("traceId", traceId);
        // 回写响应头：前端报障时可直接报 traceId 关联后端日志
        response.setHeader("X-Trace-Id", traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 请求结束清理：Tomcat 线程池复用，不清理会串到下一个请求
            MDC.remove("traceId");
        }
    }
}
