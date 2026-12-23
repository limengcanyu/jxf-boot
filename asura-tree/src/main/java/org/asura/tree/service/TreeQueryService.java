package org.asura.tree.service;

import lombok.extern.slf4j.Slf4j;
import org.asura.tree.domain.TreeCriteria;
import org.asura.tree.domain.TreeNode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 树查询：先建树，再按条件剪枝。
 *
 * 规则：
 * - 不传条件返回整棵树；
 * - 传 folderId 只返回该节点的子树；子树根自身也按条件判定，整枝一个都不命中时返回空列表
 *   （返回一个没有子节点的空壳文件夹会让前端以为"这个目录是空的"，而实际是"没有匹配项"）；
 * - name / type 对节点逐个匹配，"自身命中或有命中后代"的节点保留，保证层级路径完整；
 * - 返回的节点全部是新建的（{@link TreeBuilder#build} 入口即逐个复制），调用方改结果不会污染入参；
  注意"无条件查询"分支直接返回建好的森林、没有再拷一层，这是刻意的，不是漏写。
 */
@Slf4j
@Service
public class TreeQueryService {

    private final TreeBuilder builder;

    public TreeQueryService(TreeBuilder builder) {
        this.builder = builder;
    }

    public List<TreeNode> query(List<TreeNode> flatNodes, TreeCriteria criteria) {
        List<TreeNode> forest = builder.build(flatNodes);
        if (criteria == null || criteria.isEmpty()) {
            return forest;
        }

        String name = trimToNull(criteria.getNameKeyword());
        String type = trimToNull(criteria.getType());
        String folderId = trimToNull(criteria.getFolderId());

        if (folderId != null) {
            TreeNode folder = find(forest, folderId);
            if (folder == null) {
                log.debug("folderId={} 不存在，返回空结果", folderId);
                return List.of();
            }
            TreeNode filtered = filter(folder, name, type);
            return filtered == null ? List.of() : List.of(filtered);
        }

        List<TreeNode> result = new ArrayList<>();
        for (TreeNode root : forest) {
            TreeNode filtered = filter(root, name, type);
            if (filtered != null) {
                result.add(filtered);
            }
        }
        return result;
    }

    private TreeNode filter(TreeNode node, String name, String type) {
        List<TreeNode> keptChildren = new ArrayList<>();
        for (TreeNode child : node.getChildren()) {
            TreeNode kept = filter(child, name, type);
            if (kept != null) {
                keptChildren.add(kept);
            }
        }

        // 保留条件只看"自身命中或有命中后代"，不看节点类型。
        // 早先写的是 node.isFolder() && !keptChildren.isEmpty()，用 type=="folder" 判断"是不是容器"，
        // 于是 plan / checklist 这类也带子节点的类型一旦不命中条件，它后面命中的子孙会被整枝丢掉。
        boolean selfMatched = matchesName(node, name) && matchesType(node, type);
        if (selfMatched || !keptChildren.isEmpty()) {
            TreeNode copy = TreeBuilder.copyShallow(node);
            copy.setChildren(keptChildren);
            return copy;
        }
        return null;
    }

    private boolean matchesName(TreeNode node, String name) {
        if (name == null) {
            return true;
        }
        // 用 Locale.ROOT：土耳其语环境里 "I".toLowerCase() 是 "ı"，"FILE" 与 "file" 会匹配不上。
        // 这里的比较对象是用户输入的中英文名，与运行环境的区域设置无关。
        return node.getName() != null
                && node.getName().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT));
    }

    private boolean matchesType(TreeNode node, String type) {
        return type == null || type.equals(node.getType());
    }

    private TreeNode find(List<TreeNode> nodes, String id) {
        for (TreeNode node : nodes) {
            if (id.equals(node.getId())) {
                return node;
            }
            TreeNode found = find(node.getChildren(), id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
