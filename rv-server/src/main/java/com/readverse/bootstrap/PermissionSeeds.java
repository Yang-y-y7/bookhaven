package com.readverse.bootstrap;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理端按钮权限目录：全量种子（{@code DataInitializer.seedPermissions}）的唯一事实源。
 *
 * <p>老库升级补丁 {@code ensureAuditPermissions} 不消费本目录：它是针对历史版本的一次性冻结迁移，
 * 刻意只覆盖 content 域的那几个码。若把它泛化成遍历本目录，会把 system:* 权限一并绑给 OPERATOR，
 * 构成越权——因此补丁与目录各自维护，本目录只保证「全新库种子不缺权限」。
 *
 * <p>为什么单独抽出来：{@code @PreAuthorize} 里写的权限码如果没登记进种子，
 * 接口在库里永远授不出这个权限——表现为"管理员点按钮 403"，且只有全新库首启才暴露。
 * 抽成常量后，{@code PermissionSeedCoverageTest} 能反射控制器注解与这份目录比对，
 * 把这类漏登记挡在测试阶段。
 *
 * <p>父菜单用 code 引用而非自增 ID：种子阶段菜单 ID 是插入后才有的，
 * 用 code 解耦可以让目录保持纯数据、可被测试直接读取。
 */
public final class PermissionSeeds {

    /** 一条按钮权限：所属菜单以 code 引用。 */
    public record Button(String code, String name, String parentMenuCode, int sort) {
    }

    private static final List<Button> BUTTONS = List.of(
            // 书籍管理
            new Button("content:book:list", "书籍查询", "menu:content:books", 1),
            new Button("content:book:add", "新增书籍", "menu:content:books", 2),
            new Button("content:book:edit", "编辑书籍", "menu:content:books", 3),
            new Button("content:book:delete", "删除书籍", "menu:content:books", 4),
            new Button("content:book:publish", "上下架", "menu:content:books", 5),
            // 章节管理
            new Button("content:chapter:list", "章节查询", "menu:content:chapters", 1),
            new Button("content:chapter:add", "新增章节", "menu:content:chapters", 2),
            new Button("content:chapter:edit", "编辑章节", "menu:content:chapters", 3),
            new Button("content:chapter:delete", "删除章节", "menu:content:chapters", 4),
            new Button("content:chapter:publish", "发布章节", "menu:content:chapters", 5),
            new Button("content:chapter:review", "复核章节", "menu:content:chapters", 6),
            // 评论管理
            new Button("content:comment:list", "评论查询", "menu:content:comments", 1),
            new Button("content:comment:hide", "评论隐藏恢复", "menu:content:comments", 2),
            new Button("content:comment:delete", "评论删除", "menu:content:comments", 3),
            // 敏感词库
            new Button("content:sensitive:list", "敏感词查询", "menu:content:sensitive-words", 1),
            new Button("content:sensitive:add", "敏感词新增导入", "menu:content:sensitive-words", 2),
            new Button("content:sensitive:edit", "敏感词启停修改", "menu:content:sensitive-words", 3),
            new Button("content:sensitive:delete", "敏感词删除", "menu:content:sensitive-words", 4),
            // 作者管理
            new Button("content:author:list", "作者查询", "menu:content:authors", 1),
            new Button("content:author:add", "新增作者", "menu:content:authors", 2),
            new Button("content:author:edit", "编辑作者", "menu:content:authors", 3),
            new Button("content:author:delete", "删除作者", "menu:content:authors", 4),
            new Button("content:author:audit", "审核作者", "menu:content:authors", 5),
            // 分类管理
            new Button("content:category:list", "分类查询", "menu:content:categories", 1),
            new Button("content:category:add", "新增分类", "menu:content:categories", 2),
            new Button("content:category:edit", "编辑分类", "menu:content:categories", 3),
            new Button("content:category:delete", "删除分类", "menu:content:categories", 4),
            // 书源管理
            new Button("crawl:source:list", "书源查询", "menu:operation:sources", 1),
            new Button("crawl:source:add", "新增书源", "menu:operation:sources", 2),
            new Button("crawl:source:edit", "编辑书源", "menu:operation:sources", 3),
            new Button("crawl:source:delete", "删除书源", "menu:operation:sources", 4),
            new Button("crawl:source:test", "测试书源", "menu:operation:sources", 5),
            // 采集任务
            new Button("crawl:task:list", "任务查询", "menu:operation:tasks", 1),
            new Button("crawl:task:retry", "重试任务", "menu:operation:tasks", 2),
            // 积分商品
            new Button("points:goods:list", "商品查询", "menu:points:goods", 1),
            new Button("points:goods:add", "新增商品", "menu:points:goods", 2),
            new Button("points:goods:edit", "编辑商品", "menu:points:goods", 3),
            new Button("points:goods:delete", "删除商品", "menu:points:goods", 4),
            // 兑换订单
            new Button("points:order:list", "订单查询", "menu:points:orders", 1),
            // 用户管理
            new Button("system:user:list", "用户查询", "menu:system:users", 1),
            new Button("system:user:edit", "用户编辑", "menu:system:users", 2),
            // 角色权限
            new Button("system:role:list", "角色查询", "menu:system:roles", 1),
            new Button("system:role:add", "新增角色", "menu:system:roles", 2),
            new Button("system:role:edit", "编辑角色", "menu:system:roles", 3),
            new Button("system:role:delete", "删除角色", "menu:system:roles", 4),
            new Button("system:role:assign", "分配权限", "menu:system:roles", 5),
            // 系统管理
            new Button("system:permission:list", "权限查询", "menu:system", 1),
            new Button("system:log:list", "操作日志", "menu:system", 2),
            // 数据看板
            new Button("stats:view", "看板查看", "menu:dashboard", 1));

    private PermissionSeeds() {
    }

    /** 全部按钮权限（顺序即菜单内展示顺序）。 */
    public static List<Button> buttons() {
        return BUTTONS;
    }

    /** 全部按钮权限码，供覆盖测试与排查使用。 */
    public static Set<String> codes() {
        return BUTTONS.stream().map(Button::code).collect(Collectors.toUnmodifiableSet());
    }
}
