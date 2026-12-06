package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.service.ChapterService;
import com.readverse.content.vo.ChapterDetailVO;
import com.readverse.framework.ratelimit.RateLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 门户章节接口：章节正文读取。
 * 标注 @RateLimit（IP 维度 120 req/s），经布隆过滤 + 空值缓存 + 二级缓存三级防护后才回源 DB。
 */
@RestController
@RequestMapping("/api/portal/chapters")
@RequiredArgsConstructor
public class PortalChapterController {

    private final ChapterService chapterService;

    /** 章节正文：布隆过滤 → 空值缓存 → 二级缓存 → DB 回源四级防护。 */
    @GetMapping("/{id}")
    // 限流接入点：按章节 ID 分 key，IP 维度 120 次/秒；恶意刷不存在的 ID 会被布隆前置拦截
    @RateLimit(key = "'chapter:' + #id", permits = 120, windowSeconds = 1, dimension = "IP")
    public R<ChapterDetailVO> detail(@PathVariable Long id) {
        return R.ok(chapterService.detail(id));
    }
}
