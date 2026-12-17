package org.asura.ai.service.impl;

import jakarta.annotation.Resource;
import org.asura.ai.entity.DocumentCategory;
import org.asura.ai.mapper.DocumentCategoryMapper;
import org.asura.ai.service.CategoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 文档分类服务实现类
 */
@Service
public class CategoryServiceImpl implements CategoryService {

    private static final Logger logger = LoggerFactory.getLogger(CategoryServiceImpl.class);

    @Resource
    private DocumentCategoryMapper categoryMapper;

    @Override
    @Transactional
    public DocumentCategory createCategory(DocumentCategory category) {
        ensureParentIsValid(category.getId(), category.getParentId());
        category.setCreatedAt(LocalDateTime.now());
        category.setUpdatedAt(LocalDateTime.now());
        categoryMapper.insert(category);
        logger.info("创建分类: {}", category.getName());
        return category;
    }

    @Override
    public List<DocumentCategory> getAllCategories() {
        return categoryMapper.selectList(null);
    }

    @Override
    public List<DocumentCategory> getCategoryTree() {
        List<DocumentCategory> allCategories = categoryMapper.selectList(null);
        
        Map<String, List<DocumentCategory>> childrenMap = allCategories.stream()
                .filter(c -> c.getParentId() != null && !c.getParentId().isEmpty())
                .collect(Collectors.groupingBy(DocumentCategory::getParentId));

        List<DocumentCategory> rootCategories = allCategories.stream()
                .filter(c -> c.getParentId() == null || c.getParentId().isEmpty())
                .collect(Collectors.toList());

        rootCategories.sort(SORT_ORDER);
        buildTree(rootCategories, childrenMap);
        return rootCategories;
    }

    /**
     * 递归挂载子节点。
     *
     * <p>注意这里不需要防环：环上的节点每个都有 {@code parentId}，因此都不是根，
     * 而遍历是从根往下走的，环根本走不到——它们的结果不是死循环，而是**从树上消失**
     * （见 {@link #ensureParentIsValid}）。真正能把这个递归打爆的只有"根节点同时又出现在
     * 自己的子树里"，而那要求根的 {@code parentId} 非空，和根的定义矛盾。
     */
    private void buildTree(List<DocumentCategory> categories, Map<String, List<DocumentCategory>> childrenMap) {
        for (DocumentCategory category : categories) {
            List<DocumentCategory> children = childrenMap.getOrDefault(category.getId(), new ArrayList<>());
            children.sort(SORT_ORDER);
            // 挂到父节点上——原来只排序不挂载，子分类算完就丢了，
            // /api/categories/tree 实际返回的是一层根节点列表。
            category.setChildren(children);
            buildTree(children, childrenMap);
        }
    }

    /**
     * 拒绝把分类挂到自己或自己的后代下面。
     *
     * <p>"挂成环"的后果不是报错而是**静默消失**：A.parent = B、B.parent = A 之后，
     * 两个都不是根节点，{@code getCategoryTree} 从根往下走永远走不到它们，
     * 于是分类还在库里、文档还挂着它，但界面上再也看不见了。
     */
    private void ensureParentIsValid(String id, String parentId) {
        if (id == null || id.isEmpty() || parentId == null || parentId.isEmpty()) {
            return;
        }
        if (parentId.equals(id)) {
            throw new IllegalArgumentException("分类不能挂到自己下面：id=" + id);
        }
        Set<String> visited = new HashSet<>();
        String cursor = parentId;
        while (cursor != null && !cursor.isEmpty() && visited.add(cursor)) {
            if (cursor.equals(id)) {
                throw new IllegalArgumentException("分类不能挂到自己的子分类下面，会形成环：id=" + id + "，parentId=" + parentId);
            }
            DocumentCategory parent = categoryMapper.selectById(cursor);
            cursor = parent == null ? null : parent.getParentId();
        }
    }

    /** 同级排序：sortOrder 升序，未填的排最后。 */
    private static final Comparator<DocumentCategory> SORT_ORDER = (a, b) -> {
        if (a.getSortOrder() == null && b.getSortOrder() == null) return 0;
        if (a.getSortOrder() == null) return 1;
        if (b.getSortOrder() == null) return -1;
        return a.getSortOrder().compareTo(b.getSortOrder());
    };

    @Override
    public DocumentCategory getCategoryById(String id) {
        return categoryMapper.selectById(id);
    }

    @Override
    @Transactional
    public DocumentCategory updateCategory(String id, DocumentCategory category) {
        DocumentCategory existing = categoryMapper.selectById(id);
        if (existing != null) {
            ensureParentIsValid(id, category.getParentId());
            existing.setName(category.getName());
            existing.setParentId(category.getParentId());
            existing.setDescription(category.getDescription());
            existing.setSortOrder(category.getSortOrder());
            existing.setUpdatedAt(LocalDateTime.now());
            categoryMapper.updateById(existing);
            logger.info("更新分类: {}", id);
        }
        return existing;
    }

    @Override
    @Transactional
    public void deleteCategory(String id) {
        categoryMapper.deleteById(id);
        logger.info("删除分类: {}", id);
    }
}