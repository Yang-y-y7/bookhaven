// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.common.exception.BizException;
import com.readverse.common.exception.ErrorCode;
import com.readverse.content.dto.CategorySaveRequest;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ContentCategory;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentCategoryMapper;
import com.readverse.content.vo.CategoryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分类服务：分类树构建（悬空父节点兜底为根）与 CRUD，删除前校验子分类与书籍引用。
 */
@Service
@RequiredArgsConstructor
public class CategoryService {

    // 分类表读写
    private final ContentCategoryMapper categoryMapper;
    // 书籍表（校验分类引用）
    private final ContentBookMapper bookMapper;

    /** 全量分类列表（含停用），按 sort 升序管理端展示。 */
    public List<ContentCategory> listAll() {
        return categoryMapper.selectList(Wrappers.<ContentCategory>lambdaQuery()
                // 先按 sort 再按 id 排序，sort 相同时入库早的靠前，顺序稳定
                .orderByAsc(ContentCategory::getSort).orderByAsc(ContentCategory::getId));
    }

    /** 门户分类树：过滤停用节点后建树。 */
    public List<CategoryVO> tree() {
        // status 为 null 视为启用，门户侧只暴露启用分类
        List<ContentCategory> categories = listAll().stream()
                .filter(c -> c.getStatus() == null || c.getStatus() == 1)
                .toList();
        return buildTree(categories);
    }

    /** 内存建树：两趟遍历，先注册全部节点再挂父子关系，悬空父节点兜底为根。 */
    public List<CategoryVO> buildTree(List<ContentCategory> categories) {
        // 第一趟：全部分类转 VO 节点并按 ID 建索引，保证任意节点 O(1) 定位
        Map<Long, CategoryVO> nodes = new HashMap<>();
        // 根节点容器
        List<CategoryVO> roots = new ArrayList<>();
        for (ContentCategory category : categories) {
            // 转 VO 并按 ID 入图（children 初始化为空列表）
            nodes.put(category.getId(), new CategoryVO(category.getId(), category.getParentId(),
                    category.getName(), category.getCode(), category.getSort(), category.getIcon(), new ArrayList<>()));
        }
        // 第二趟：parentId=0 或父节点不存在（悬空引用，防脏数据断链）时挂为根
        for (ContentCategory category : categories) {
            // 当前节点
            CategoryVO node = nodes.get(category.getId());
            if (category.getParentId() == null || category.getParentId() == 0 || !nodes.containsKey(category.getParentId())) {
                // 顶级或悬空父节点：挂为根
                roots.add(node);
            } else {
                // 正常父子关系：挂到父节点的 children
                nodes.get(category.getParentId()).children().add(node);
            }
        }
        // 根节点按 sort 排序，null sort 排最后，前端展示顺序稳定
        roots.sort(Comparator.comparing(CategoryVO::sort, Comparator.nullsLast(Integer::compareTo)));
        return roots;
    }

    /** 新建分类：code 唯一，parentId 缺省为顶级（0）。 */
    @Transactional
    public ContentCategory create(CategorySaveRequest request) {
        // 分类编码唯一校验，门户侧靠 code 识别分类
        Long exists = categoryMapper.selectCount(Wrappers.<ContentCategory>lambdaQuery()
                .eq(ContentCategory::getCode, request.code()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "分类编码已存在");
        }
        // 构造分类实体
        ContentCategory category = new ContentCategory();
        // parentId 为空按顶级分类处理，与建树逻辑的 0 值约定一致
        category.setParentId(request.parentId() == null ? 0L : request.parentId());
        category.setName(request.name());
        category.setCode(request.code());
        category.setSort(request.sort() == null ? 0 : request.sort());
        category.setIcon(request.icon());
        category.setStatus(request.status() == null ? 1 : request.status());
        // 入库
        categoryMapper.insert(category);
        return category;
    }

    // 更新分类入口
    @Transactional
    public ContentCategory update(Long id, CategorySaveRequest request) {
        // 查分类，不存在抛 404
        ContentCategory category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        // 禁止把自己挂成自己的父节点，否则建树时形成自环
        if (id.equals(request.parentId())) {
            throw new BizException("分类不能以自己为父分类");
        }
        // 覆盖资料字段
        category.setParentId(request.parentId() == null ? 0L : request.parentId());
        category.setName(request.name());
        category.setCode(request.code());
        // sort/status 为 null 时保留原值，避免未传字段被置空
        if (request.sort() != null) {
            category.setSort(request.sort());
        }
        category.setIcon(request.icon());
        if (request.status() != null) {
            category.setStatus(request.status());
        }
        // 更新入库
        categoryMapper.updateById(category);
        return category;
    }

    /** 删除分类：先校验无子分类且无书籍引用，拒绝级联删除防误伤。 */
    @Transactional
    public void delete(Long id) {
        // 有子分类时禁止删除，防止子节点悬空
        Long children = categoryMapper.selectCount(Wrappers.<ContentCategory>lambdaQuery()
                .eq(ContentCategory::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException(ErrorCode.CONFLICT, "请先删除子分类");
        }
        // 分类下还有书时禁止删除，防止书籍 categoryId 悬空
        Long books = bookMapper.selectCount(Wrappers.<ContentBook>lambdaQuery()
                .eq(ContentBook::getCategoryId, id));
        if (books != null && books > 0) {
            throw new BizException(ErrorCode.CONFLICT, "该分类下仍有书籍，不能删除");
        }
        // 校验通过：删除
        categoryMapper.deleteById(id);
    }

    /** 分类名兜底查询：ID 为空或分类不存在统一返回"未分类"。 */
    public String nameOf(Long id) {
        if (id == null) {
            return "未分类";
        }
        // 按 ID 查分类
        ContentCategory category = categoryMapper.selectById(id);
        // 不存在兜底"未分类"
        return category == null ? "未分类" : category.getName();
    }
}
