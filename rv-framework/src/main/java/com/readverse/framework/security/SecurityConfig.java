package com.readverse.framework.security;

import jakarta.servlet.Filter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 核心配置：无状态 JWT 方案 + 路径级授权规则 + 方法级注解鉴权。
 *
 * <p>授权分层设计：
 * <ul>
 *   <li>认证接口 /api/auth/** 与门户只读 GET 接口放行（游客可浏览）；</li>
 *   <li>门户个人数据（书架/进度/积分/签到）要求登录；</li>
 *   <li>/api/admin/** 要求 ADMIN 或 OPERATOR 角色，其内部再由
 *       @PreAuthorize("hasAuthority(...)") 做权限点细控；</li>
 *   <li>自定义 401/403 处理器统一返回 R 结构 JSON，前端可编程识别。</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** 安全过滤链：禁用 CSRF/Session（无状态），JWT 过滤器插在用户名密码过滤器之前。 */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtFilter,
                                                   RestAuthenticationEntryPoint entryPoint,
                                                   RestAccessDeniedHandler deniedHandler) throws Exception {
        http
                // 无状态 JWT 方案不需要 CSRF 防护（无 Cookie 会话可被 CSRF 利用）
                .csrf(AbstractHttpConfigurer::disable)
                // 启用下方 corsConfigurationSource 定义的 CORS 规则
                .cors(Customizer.withDefaults())
                // 完全无状态：不创建/不使用 HttpSession
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 401/403 统一走自定义 JSON 处理器，替代默认的错误页重定向
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .authorizeHttpRequests(auth -> auth
                        // 登录/注册/刷新 Token 对游客开放
                        .requestMatchers("/api/auth/**").permitAll()
                        // 门户只读 GET 接口放行：游客可浏览首页/书库/章节/榜单/书评
                        .requestMatchers(HttpMethod.GET,
                                "/api/portal/home",
                                "/api/portal/categories/**",
                                "/api/portal/books/**",
                                "/api/portal/chapters/**",
                                "/api/portal/search",
                                "/api/portal/rankings",
                                "/api/portal/ratings/**",
                                "/api/portal/comments/**").permitAll()
                        // 门户个人数据必须登录：书架/进度/评分/积分/签到
                        .requestMatchers("/api/portal/bookshelf/**", "/api/portal/read-record/**",
                                "/api/portal/ratings/**", "/api/portal/points/**", "/api/portal/sign-in/**").authenticated()
                        // 管理端先卡角色，内部再由 @PreAuthorize 做权限点细控
                        .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "OPERATOR")
                        // 静态资源与运维端点放行
                        .requestMatchers("/uploads/**", "/actuator/**", "/v3/api-docs/**",
                                "/swagger-ui/**", "/swagger-ui.html", "/doc.html", "/error").permitAll()
                        // 兜底：其余一切请求都需要认证
                        .anyRequest().authenticated())
                // JWT 过滤器插在 UsernamePasswordAuthenticationFilter 之前，
                // 使 SecurityContext 在授权判断前就已持有登录身份
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** BCrypt 密码编码器（自带随机盐，登录用 matches 比对）。 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 暴露 AuthenticationManager（当前登录采用自校验方式，此 Bean 备用）。 */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    /** 全局 CORS：放开常见方法与头，暴露 Authorization / X-Trace-Id 供前端读取。 */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // 演示项目放开全部来源；生产应收敛为白名单
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        // Authorization（Token 刷新）与 X-Trace-Id（链路关联）允许前端 JS 读取
        config.setExposedHeaders(List.of("Authorization", "X-Trace-Id"));
        // 不携带 Cookie：身份走 Authorization 头而非 Cookie
        config.setAllowCredentials(false);
        // 预检请求缓存 1 小时，减少 OPTIONS 往返
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
