package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.result.PageResult;
import com.readverse.content.entity.ContentAuditLog;
import com.readverse.content.mapper.ContentAuditLogMapper;
import com.readverse.content.vo.AuditLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 审核历史服务：统一记录入口 + 管理端查询。
 * 留痕口径：只记异常与人工动作，机审自动通过不打历史。
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    /** 业务类型：章节 */
    public static final String BIZ_CHAPTER = "CHAPTER";
    /** 业务类型：作者 */
    public static final String BIZ_AUTHOR = "AUTHOR";
    /** 业务类型：评论 */
    public static final String BIZ_COMMENT = "COMMENT";

    private final ContentAuditLogMapper auditLogMapper;

    /** 记录一条审核/机审历史（与业务写入同事务时天然同事务提交）。 */
    public void record(String bizType, Long bizId, String action,
                       Long operatorId, String fromStatus, String toStatus, String remark) {
        ContentAuditLog entity = new ContentAuditLog();
        entity.setBizType(bizType);
        entity.setBizId(bizId == null ? 0L : bizId);
        entity.setAction(action);
        entity.setOperatorId(operatorId == null ? 0L : operatorId);
        entity.setFromStatus(fromStatus);
        entity.setToStatus(toStatus);
        entity.setRemark(remark);
        auditLogMapper.insert(entity);
    }

    /** 管理端历史分页：bizType/bizId 过滤，时间倒序。 */
    public PageResult<AuditLogVO> page(String bizType, Long bizId, long current, long size) {
        Page<ContentAuditLog> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        IPage<ContentAuditLog> result = auditLogMapper.selectPage(page, Wrappers.<ContentAuditLog>lambdaQuery()
                .eq(StringUtils.hasText(bizType), ContentAuditLog::getBizType, bizType)
                .eq(bizId != null, ContentAuditLog::getBizId, bizId)
                .orderByDesc(ContentAuditLog::getCreateTime));
        List<AuditLogVO> records = result.getRecords().stream()
                .map(entity -> new AuditLogVO(entity.getId(), entity.getBizType(), entity.getBizId(),
                        entity.getAction(), entity.getOperatorId(), entity.getFromStatus(),
                        entity.getToStatus(), entity.getRemark(), entity.getCreateTime()))
                .toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }
}
