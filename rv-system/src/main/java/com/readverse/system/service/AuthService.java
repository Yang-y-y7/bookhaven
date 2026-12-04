package com.readverse.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.framework.security.JwtProperties;
import com.readverse.framework.security.JwtService;
import com.readverse.framework.security.LoginUser;
import com.readverse.framework.security.SecurityUtils;
import com.readverse.framework.security.TokenStore;
import com.readverse.system.dto.LoginRequest;
import com.readverse.system.dto.PasswordChangeRequest;
import com.readverse.system.dto.RegisterRequest;
import com.readverse.system.entity.SysPermission;
import com.readverse.system.entity.SysRole;
import com.readverse.system.entity.SysRolePermission;
import com.readverse.system.entity.SysUser;
import com.readverse.system.entity.SysUserRole;
import com.readverse.system.mapper.SysPermissionMapper;
import com.readverse.system.mapper.SysRoleMapper;
import com.readverse.system.mapper.SysRolePermissionMapper;
import com.readverse.system.mapper.SysUserMapper;
import com.readverse.system.mapper.SysUserRoleMapper;
import com.readverse.system.vo.LoginResponse;
import com.readverse.system.vo.UserInfo;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 认证服务：注册 / 登录 / Token 刷新 / 登出 / 改密。
 *
 * <p>核心设计：JWT 载荷只携带 userId / username / jti，
 * 登录用户的角色与权限快照存入 Redis TokenStore（按 jti 索引），
 * 因此登出、刷新时可以直接删除会话实现"主动作废"，弥补 JWT 无法撤销的缺陷。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final TokenStore tokenStore;

    /**
     * 登录：校验用户名密码与账号状态，签发 Access + Refresh 双 Token，
     * 并把登录用户（含角色/权限快照）写入 TokenStore。
     *
     * @param request 登录请求（用户名 + 明文密码）
     * @return 双 Token 与用户信息
     * @throws BizException 凭证错误（INVALID_CREDENTIALS）或账号被禁用
     */
    @Transactional
    public LoginResponse login(LoginRequest request) {
        // 按用户名唯一条件查询用户记录
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.username()));
        // 用户不存在或密码不匹配均返回同一错误码，避免暴露"账号是否存在"信息
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new BizException(ErrorCode.INVALID_CREDENTIALS);
        }
        // 二次校验账号状态，禁用账号不允许登录
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException("账号已被禁用");
        }
        // 更新最近登录时间后落库
        user.setLastLoginTime(LocalDateTime.now());
        userMapper.updateById(user);

        // 组装登录用户快照（含角色与权限）
        LoginUser loginUser = buildLoginUser(user);
        // 签发 Access + Refresh 双 Token
        JwtService.TokenPair pair = jwtService.createTokens(user.getId(), user.getUsername());
        // Access 与 Refresh 各自持有独立 jti，均纳入 TokenStore 管控，实现可主动撤销
        tokenStore.save(pair.accessJti(), loginUser, jwtProperties.getAccessTtlSeconds());
        tokenStore.save(pair.refreshJti(), loginUser, jwtProperties.getRefreshTtlSeconds());
        // 返回双 Token、有效期与用户信息（角色/权限）
        return new LoginResponse(pair.accessToken(), pair.refreshToken(), pair.expiresIn(), toUserInfo(loginUser));
    }


    /**
     * 刷新 Token：校验 Refresh Token 有效性与类型后轮换新 Token 对。
     *
     * <p>采用"一次性 Refresh Token"策略：旧 Refresh Token 在 TokenStore 中
     * 立即删除再签发新对，被盗用的旧 Token 无法二次使用。
     *
     * @throws BizException Token 非法、类型不符或会话已注销（UNAUTHORIZED）
     */
    public LoginResponse refresh(String refreshToken) {
        Claims claims;
        try {
            claims = jwtService.parse(refreshToken);
        } catch (Exception e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        // 类型校验：防止拿 Access Token 调刷新接口
        if (!jwtService.isRefresh(claims)) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        // 以 jti 从 TokenStore 读取登录快照，不存在说明已登出/被撤销
        LoginUser loginUser = tokenStore.get(claims.getId());
        if (loginUser == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        SysUser current = userMapper.selectById(loginUser.getId());
        if (current == null || current.getStatus() == null || current.getStatus() != 1) {
            // 顺带清理已失效的会话，避免残留
            tokenStore.remove(claims.getId());
            throw new BizException("账号已被禁用");
        }
        // 立即删除旧 Refresh Token，实现"一次性"策略，防止被盗用的旧 Token 二次使用
        tokenStore.remove(claims.getId());
        // 轮换签发新 Token 对并写回会话
        JwtService.TokenPair pair = jwtService.createTokens(loginUser.getId(), loginUser.getUsername());
        tokenStore.save(pair.accessJti(), loginUser, jwtProperties.getAccessTtlSeconds());
        tokenStore.save(pair.refreshJti(), loginUser, jwtProperties.getRefreshTtlSeconds());
        return new LoginResponse(pair.accessToken(), pair.refreshToken(), pair.expiresIn(), toUserInfo(loginUser));
    }

    /**
     * 组装登录用户快照：user → roles → permissions 三段查询，
     * 结果缓存进 TokenStore，后续请求无需再查库鉴权。
     */
    public LoginUser buildLoginUser(SysUser user) {
        // 第一段：查该用户的所有角色关联 id
        List<Long> roleIds = userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                        .eq(SysUserRole::getUserId, user.getId()))
                .stream().map(SysUserRole::getRoleId).distinct().toList();
        // 第二段：由角色 id 批量查询角色及其编码
        List<SysRole> roles = roleIds.isEmpty() ? List.of() : roleMapper.selectBatchIds(roleIds);
        Set<String> roleCodes = roles.stream().map(SysRole::getCode).collect(Collectors.toCollection(LinkedHashSet::new));

        // 第三段：由角色 id 查所有关联权限 id，再批量查权限实体
        List<Long> permissionIds = roleIds.isEmpty() ? List.of() : rolePermissionMapper.selectList(
                        Wrappers.<SysRolePermission>lambdaQuery().in(SysRolePermission::getRoleId, roleIds))
                .stream().map(SysRolePermission::getPermissionId).distinct().toList();
        List<SysPermission> permissions = permissionIds.isEmpty() ? List.of() : permissionMapper.selectBatchIds(permissionIds);
        // 提取权限编码，过滤空值，保证顺序去重
        Set<String> permissionCodes = permissions.stream()
                .map(SysPermission::getCode)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // 组装登录用户快照
        return LoginUser.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .roles(roleCodes)
                .permissions(permissionCodes)
                .build();
    }


    /**
     * 注册：用户名查重后创建用户（BCrypt 加密密码），并自动绑定 READER 角色。
     *
     * @throws BizException 用户名已存在（CONFLICT）
     */
    @Transactional
    public UserInfo register(RegisterRequest request) {
        // 按用户名统计是否已存在，做查重
        Long exists = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.username()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "用户名已存在");
        }
        // 组装新用户并写入数据库
        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname());
        user.setStatus(1);
        user.setDeleted(0);
        userMapper.insert(user);

        // 查询 READER 角色并自动为用户绑定
        SysRole readerRole = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, "READER"));
        if (readerRole != null) {
            SysUserRole userRole = new SysUserRole();
            userRole.setUserId(user.getId());
            userRole.setRoleId(readerRole.getId());
            userRoleMapper.insert(userRole);
        }
        // 返回不含敏感信息的用户视图
        return toUserInfo(buildLoginUser(user));
    }

    /**
     * 登出：同时从 TokenStore 移除 Access 与 Refresh 两个会话。
     * Token 解析失败时静默忽略，保证登出接口幂等。
     */
    public void logout(String accessToken, String refreshToken) {
        removeQuietly(accessToken, true);
        removeQuietly(refreshToken, false);
    }

    private void removeQuietly(String token, boolean access) {
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            Claims claims = jwtService.parse(token);
            if (access && !jwtService.isAccess(claims)) {
                return;
            }
            if (!access && !jwtService.isRefresh(claims)) {
                return;
            }
            tokenStore.remove(claims.getId());
        } catch (Exception ignored) {
        }
    }

    /** 查询当前登录用户信息（直接取自 SecurityContext 中的登录快照）。 */
    public UserInfo currentUser() {
        return toUserInfo(SecurityUtils.getLoginUser());
    }

    /**
     * 修改密码：校验旧密码后更新为新密码（BCrypt 加密）。
     *
     * @throws BizException 旧密码不正确
     */
    @Transactional
    public void changePassword(PasswordChangeRequest request) {
        // 从 SecurityContext 取当前登录用户 id
        Long userId = SecurityUtils.requireUserId();
        // 按 id 查询用户记录
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        // 校验旧密码是否正确
        if (!passwordEncoder.matches(request.oldPassword(), user.getPassword())) {
            throw new BizException("旧密码不正确");
        }
        // 对新密码 BCrypt 加密后更新用户
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        userMapper.updateById(user);
    }



    /** LoginUser 快照转前端 UserInfo 视图对象。 */
    private UserInfo toUserInfo(LoginUser user) {
        return new UserInfo(user.getId(), user.getUsername(), user.getNickname(), user.getAvatar(),
                user.getRoles() == null ? Set.of() : user.getRoles(),
                user.getPermissions() == null ? Set.of() : user.getPermissions());
    }
}