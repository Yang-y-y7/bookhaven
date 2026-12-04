package com.readverse.framework.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 登录用户模型：实现 Spring Security UserDetails，同时承担
 * "TokenStore 中的会话快照"与"SecurityContext 中的认证主体"两个角色。
 *
 * <p>roles 映射为 ROLE_ 前缀 Authority（供 hasRole 判断），
 * permissions 原样作为 Authority（供 hasAuthority 判断），
 * 两者合成 authorities 后即可同时支持角色与权限点两级鉴权。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser implements UserDetails {

    private Long id;
    private String username;
    private String nickname;
    private String avatar;
    private Set<String> roles;
    private Set<String> permissions;

    /** 合成权限集合：角色加 ROLE_ 前缀 + 权限点原样输出。 */
    @JsonIgnore
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        Set<String> authorities = new LinkedHashSet<>();
        if (roles != null) {
            // 角色统一补 ROLE_ 前缀，供 hasRole("ADMIN") 判断（已带前缀则不重复加）
            authorities.addAll(roles.stream().map(r -> r.startsWith("ROLE_") ? r : "ROLE_" + r).collect(Collectors.toSet()));
        }
        if (permissions != null) {
            // 权限点原样输出，供 hasAuthority("content:book:list") 精确匹配
            authorities.addAll(permissions);
        }
        return authorities.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toSet());
    }

    /** 会话快照不携带密码：密码比对只发生在登录时刻。 */
    @JsonIgnore
    @Override
    public String getPassword() {
        return null;
    }

    // 账号状态四项恒为 true：状态校验由登录时的数据库查询负责，快照不再重复判断

    @JsonIgnore
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isEnabled() {
        return true;
    }
}
