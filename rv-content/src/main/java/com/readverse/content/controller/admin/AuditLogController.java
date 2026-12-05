package com.readverse.content.controller.admin;

import com.readverse.common.result.PageResult;
import com.readverse.common.result.R;
import com.readverse.content.service.AuditLogService;
import com.readverse.content.vo.AuditLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审核历史查询接口：按业务类型/业务 ID 过滤，供复核弹窗历史抽屉与审计排查使用。
 */
@RestController
@RequestMapping("/api/admin/audit-logs")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditLogService auditLogService;

    /** 审核历史分页：bizType（CHAPTER/AUTHOR/COMMENT）与 bizId 可选过滤，时间倒序。 */
    @GetMapping
    @PreAuthorize("hasAnyAuthority('content:chapter:review','content:author:audit')")
    public R<PageResult<AuditLogVO>> page(@RequestParam(required = false) String bizType,
                                          @RequestParam(required = false) Long bizId,
                                          @RequestParam(defaultValue = "1") long current,
                                          @RequestParam(defaultValue = "10") long size) {
        return R.ok(auditLogService.page(bizType, bizId, current, size));
    }
}
