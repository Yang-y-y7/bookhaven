package com.readverse.content.controller.admin;

import com.readverse.common.result.R;
import com.readverse.content.service.ContentSecurityService;
import com.readverse.content.vo.ContentSecurityStatsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内容安全看板接口：今日拦截 / 待复核数 / 复核结果 / 词库规模。
 */
@RestController
@RequestMapping("/api/admin/content-security")
@RequiredArgsConstructor
public class ContentSecurityController {

    private final ContentSecurityService contentSecurityService;

    /** 内容安全统计：看板卡片与待复核徽标共用数据源。 */
    @GetMapping("/stats")
    @PreAuthorize("hasAnyAuthority('stats:view','content:sensitive:list')")
    public R<ContentSecurityStatsVO> stats() {
        return R.ok(contentSecurityService.stats());
    }
}
