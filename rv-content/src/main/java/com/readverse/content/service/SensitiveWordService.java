// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.common.result.PageResult;
import com.readverse.content.entity.ContentSensitiveWord;
import com.readverse.content.mapper.ContentSensitiveWordMapper;
import com.readverse.content.security.SensitiveWordFilter;
import com.readverse.content.vo.SensitiveWordVO;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 敏感词库服务：CRUD + 批量导入 + DFA 扫描器热更新。
 *
 * <p>统一扫描点（SPEC 之 scanOrHold）：{@link #scan(String)} 返回命中词列表，
 * 处置由调用方决定——章节拦截待复核 / 评论直接拒绝 / 书籍元数据报错。
 * 词库任何变更后整体重建扫描器实例（volatile 替换，读无锁）；
 * 空词库时扫描器为空树，全文本通过（优雅降级）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SensitiveWordService {

    // 敏感词库读写 Mapper
    private final ContentSensitiveWordMapper sensitiveWordMapper;

    // 当前生效的 DFA 扫描器；词库变更时整体替换实例（volatile 保证读线程可见）
    private volatile SensitiveWordFilter filter;

    // 启动时按库内启用词构建扫描器（演示词由 schema.sql 种子写入）
    @PostConstruct
    public void rebuild() {
        // 查全部启用词并提取词文本
        List<String> words = sensitiveWordMapper.selectList(Wrappers.<ContentSensitiveWord>lambdaQuery()
                        .eq(ContentSensitiveWord::getEnabled, 1))
                .stream().map(ContentSensitiveWord::getWord).toList();
        // 整体替换扫描器实例（volatile 写，读线程立即可见）
        filter = new SensitiveWordFilter(words);
        // 记录词库规模
        log.info("Sensitive word filter rebuilt with {} enabled words", words.size());
    }

    /** 统一扫描点：返回文本命中的敏感词列表（未命中返回空列表）。 */
    public List<String> scan(String text) {
        // 读 volatile 快照，避免重建过程中取到半初始化实例
        SensitiveWordFilter current = filter;
        // 扫描器未初始化时全通过（优雅降级）
        return current == null ? List.of() : current.match(text);
    }

    /** 词库分页：keyword 模糊过滤。 */
    public PageResult<SensitiveWordVO> page(long current, long size, String keyword) {
        // 页码至少 1、每页最多 100
        Page<ContentSensitiveWord> page = new Page<>(Math.max(1, current), Math.min(100, Math.max(1, size)));
        // 分页查询：keyword 有值才加模糊过滤；按创建时间倒序
        IPage<ContentSensitiveWord> result = sensitiveWordMapper.selectPage(page, Wrappers.<ContentSensitiveWord>lambdaQuery()
                .like(StringUtils.hasText(keyword), ContentSensitiveWord::getWord, keyword)
                .orderByDesc(ContentSensitiveWord::getCreateTime));
        // 实体列表转 VO
        List<SensitiveWordVO> records = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 新增单个敏感词：重复返回冲突错误，变更后重建扫描器。 */
    public void add(String word) {
        // 去空白；null 视为空串
        String trimmed = word == null ? "" : word.trim();
        // 空词校验
        if (!StringUtils.hasText(trimmed)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "敏感词不能为空");
        }
        // 重复校验
        if (exists(trimmed)) {
            throw new BizException(ErrorCode.CONFLICT, "敏感词已存在");
        }
        // 构造实体
        ContentSensitiveWord entity = new ContentSensitiveWord();
        entity.setWord(trimmed);
        entity.setEnabled(1);
        // 入库并重建扫描器
        sensitiveWordMapper.insert(entity);
        rebuild();
    }

    /** 批量导入：逐词去重、跳过库中已存在，返回实际新增数量；变更后重建一次扫描器。 */
    public int addBatch(Collection<String> words) {
        // 空集合守卫
        if (words == null || words.isEmpty()) {
            return 0;
        }
        // 输入去重（保序）并剔除空白词
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String raw : words) {
            String trimmed = raw == null ? "" : raw.trim();
            if (StringUtils.hasText(trimmed)) {
                unique.add(trimmed);
            }
        }
        // 去重后为空
        if (unique.isEmpty()) {
            return 0;
        }
        // 一次查询库中已存在的词，避免逐词查库
        Set<String> existing = sensitiveWordMapper.selectList(Wrappers.<ContentSensitiveWord>lambdaQuery()
                        .in(ContentSensitiveWord::getWord, unique))
                .stream().map(ContentSensitiveWord::getWord).collect(Collectors.toSet());
        // 实际新增计数
        int added = 0;
        for (String word : unique) {
            // 已存在：跳过
            if (existing.contains(word)) {
                continue;
            }
            // 构造实体并入库
            ContentSensitiveWord entity = new ContentSensitiveWord();
            entity.setWord(word);
            entity.setEnabled(1);
            sensitiveWordMapper.insert(entity);
            added++;
        }
        // 有新增才重建，避免无谓的全量构建
        if (added > 0) {
            rebuild();
        }
        return added;
    }

    /** 启停敏感词（1=启用 0=停用），变更后重建扫描器。 */
    public void updateEnabled(Long id, Integer enabled) {
        // 查词，不存在抛 404
        ContentSensitiveWord entity = sensitiveWordMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "敏感词不存在");
        }
        // 非 1 一律视为停用
        entity.setEnabled(enabled != null && enabled == 1 ? 1 : 0);
        // 更新并重建
        sensitiveWordMapper.updateById(entity);
        rebuild();
    }

    /** 删除敏感词，变更后重建扫描器。 */
    public void delete(Long id) {
        // 删除并重建
        sensitiveWordMapper.deleteById(id);
        rebuild();
    }

    // 判重：统计库中该词的条数
    private boolean exists(String word) {
        Long count = sensitiveWordMapper.selectCount(Wrappers.<ContentSensitiveWord>lambdaQuery()
                .eq(ContentSensitiveWord::getWord, word));
        return count != null && count > 0;
    }

    // 实体转 VO
    private SensitiveWordVO toVO(ContentSensitiveWord entity) {
        return new SensitiveWordVO(entity.getId(), entity.getWord(), entity.getEnabled(), entity.getCreateTime());
    }
}
