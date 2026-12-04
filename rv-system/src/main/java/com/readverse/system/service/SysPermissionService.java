package com.readverse.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.framework.security.LoginUser;
import com.readverse.framework.security.SecurityUtils;
import com.readverse.system.entity.SysPermission;
import com.readverse.system.mapper.SysPermissionMapper;
import com.readverse.system.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限 / 菜单服务。
 *
 * <p>权限表同时承载两类数据：type=MENU 的菜单节点（含前端路由 path/component/icon）
 * 与纯权限点。管理后台侧边栏由"按当前用户权限过滤后的菜单树"动态驱动，
 * 实现不同角色看到不同菜单。
 */
@Service
@RequiredArgsConstructor
public class SysPermissionService {

    private final SysPermissionMapper permissionMapper;

    /** 查询全部权限记录（按 sort、id 升序）。 */
    public List<SysPermission> listAll() {
        return permissionMapper.selectList(Wrappers.<SysPermission>lambdaQuery()
                .orderByAsc(SysPermission::getSort).orderByAsc(SysPermission::getId));
    }

    /**
     * 当前用户的动态菜单树：只保留 MENU 类型且可见的节点，
     * ADMIN 角色拥有全部菜单，其他角色按权限编码过滤。
     */
    public List<MenuVO> menuTree() {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        Set<String> owned = loginUser.getPermissions() == null ? Set.of() : loginUser.getPermissions();
        boolean admin = loginUser.getRoles() != null && loginUser.getRoles().contains("ADMIN");
        List<SysPermission> menus = listAll().stream()
                .filter(p -> "MENU".equalsIgnoreCase(p.getType()))
                .filter(p -> Boolean.TRUE.equals(p.getVisible()))
                // ADMIN 直通，普通角色只保留其权限编码命中的菜单
                .filter(p -> admin || owned.contains(p.getCode()))
                .sorted(Comparator.comparing(SysPermission::getSort).thenComparing(SysPermission::getId))
                .toList();
        return buildTree(menus);
    }

    /** 全量菜单树（不做权限过滤），供角色授权界面勾选使用。 */
    public List<MenuVO> allMenuTree() {
        List<SysPermission> menus = listAll().stream()
                .filter(p -> "MENU".equalsIgnoreCase(p.getType()))
                .sorted(Comparator.comparing(SysPermission::getSort).thenComparing(SysPermission::getId))
                .toList();
        return buildTree(menus);
    }

    /**
     * 平铺列表转树：以 parentId 建父子关系；父节点不在集合内
     * （或为 0/null）的视为根节点，避免悬空引用丢失菜单。
     */
    private List<MenuVO> buildTree(List<SysPermission> permissions) {
        Map<Long, MenuVO> nodes = new HashMap<>();
        List<MenuVO> roots = new ArrayList<>();
        for (SysPermission permission : permissions) {
            nodes.put(permission.getId(), new MenuVO(permission.getId(), permission.getParentId(),
                    permission.getCode(), permission.getName(), permission.getPath(), permission.getComponent(),
                    permission.getIcon(), permission.getSort(), new ArrayList<>()));
        }
        Set<Long> ids = new HashSet<>(nodes.keySet());
        for (SysPermission permission : permissions) {
            MenuVO node = nodes.get(permission.getId());
            if (permission.getParentId() == null || permission.getParentId() == 0 || !ids.contains(permission.getParentId())) {
                roots.add(node);
            } else {
                MenuVO parent = nodes.get(permission.getParentId());
                if (parent != null) {
                    parent.children().add(node);
                }
            }
        }
        return roots;
    }
}
