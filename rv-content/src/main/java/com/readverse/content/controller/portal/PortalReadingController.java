package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.dto.ReadRecordRequest;
import com.readverse.content.service.ReadingService;
import com.readverse.content.vo.ReadRecordVO;
import com.readverse.framework.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 阅读进度接口：查询 / 保存阅读进度。
 */
@RestController
@RequestMapping("/api/portal/read-record")
@RequiredArgsConstructor
public class PortalReadingController {

    private final ReadingService readingService;

    /** 查询某本书的阅读进度（无记录返回 null，前端从第一章开始）。 */
    @GetMapping("/{bookId}")
    public R<ReadRecordVO> get(@PathVariable Long bookId) {
        // 用户 ID 从登录态取，不接受前端传参，防越权读他人进度
        return R.ok(readingService.getRecord(SecurityUtils.requireUserId(), bookId));
    }

    /** 保存阅读进度：upsert 进度 + 联动书架 + 异步发布阅读统计事件。 */
    @PutMapping
    public R<ReadRecordVO> save(@Valid @RequestBody ReadRecordRequest request) {
        // @Valid 先做参数校验；章节与书籍的匹配性校验在 Service 内完成
        return R.ok(readingService.saveRecord(SecurityUtils.requireUserId(), request));
    }
}
