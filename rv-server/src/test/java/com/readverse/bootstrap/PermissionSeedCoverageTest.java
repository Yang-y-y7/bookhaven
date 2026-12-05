package com.readverse.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 权限码一致性检查：{@code @PreAuthorize} 用到的每个权限码，必须能在种子目录里授出来。
 *
 * <p>这是架构一致性测试而不是行为测试——它守的是一条不可违反的约束：
 * 接口声明的权限如果种子没登记，全新库首启时任何角色都拿不到它，表现为管理员点按钮 403，
 * 而老库因为幂等补丁可能看起来正常，缺陷只在空库部署时暴露（本仓库真实踩过）。
 *
 * <p>扫描全部 {@code @RestController} 而非手写控制器清单：新增控制器自动纳入，不会漏。
 */
class PermissionSeedCoverageTest {

    /** 匹配 hasAuthority(...) / hasAnyAuthority(...) 的括号内容。 */
    private static final Pattern AUTHORITY_CALL = Pattern.compile("has(?:Any)?Authority\\(([^)]*)\\)");
    /** 从括号内容里取出单引号包裹的权限码。 */
    private static final Pattern QUOTED_CODE = Pattern.compile("'([^']+)'");

    @Test
    void everyPreAuthorizeAuthorityIsSeeded() throws Exception {
        Set<String> declared = declaredAuthorities();

        assertThat(declared).as("@PreAuthorize 里应当至少声明一个权限码").isNotEmpty();

        Set<String> missing = new TreeSet<>(declared);
        missing.removeAll(PermissionSeeds.codes());
        assertThat(missing)
                .as("以下权限码被 @PreAuthorize 使用但未登记进 PermissionSeeds，全新库首启会 403")
                .isEmpty();
    }

    private Set<String> declaredAuthorities() throws ClassNotFoundException {
        Set<String> codes = new TreeSet<>();
        for (Class<?> controller : restControllers()) {
            collect(controller.getAnnotation(PreAuthorize.class), codes);
            for (Method method : controller.getDeclaredMethods()) {
                collect(method.getAnnotation(PreAuthorize.class), codes);
            }
        }
        return codes;
    }

    private void collect(PreAuthorize annotation, Set<String> codes) {
        if (annotation == null) {
            return;
        }
        Matcher call = AUTHORITY_CALL.matcher(annotation.value());
        while (call.find()) {
            Matcher quoted = QUOTED_CODE.matcher(call.group(1));
            while (quoted.find()) {
                codes.add(quoted.group(1));
            }
        }
    }

    private Set<Class<?>> restControllers() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<Class<?>> controllers = new LinkedHashSet<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("com.readverse")) {
            controllers.add(Class.forName(definition.getBeanClassName()));
        }
        return controllers;
    }
}
