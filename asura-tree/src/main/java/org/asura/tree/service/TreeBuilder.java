package org.asura.tree.service;

import lombok.extern.slf4j.Slf4j;
import org.asura.tree.domain.TreeNode;
import org.springframework.stereotype.Component;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 扁平列表 -> 多根树。
 *
 * 生产数据里常见的三种脏情况这里都处理了：
 * 1. 父节点不存在（数据被删了一半）：该节点按根节点保留，不丢数据；
 * 2. 重复 id：保留第一个并告警，不让 toMap 抛 IllegalStateException；
 * 3. 父子互相引用成环：直接抛异常，否则任何一次遍历都会栈溢出。
 */
@Slf4j
@Component
public class TreeBuilder {

    /**
     * 中文按拼音排序，不是按 Unicode 码点。码点顺序下"乙"排在"甲"前，界面上会显得乱。
     * Collator 不是线程安全的，所以每次排序新建一个，不放进静态字段。
     */
    private Comparator<TreeNode> byName() {
        Collator collator = Collator.getInstance(Locale.CHINA);
        return (left, right) -> {
            String leftName = left.getName();
            String rightName = right.getName();
            if (leftName == null || rightName == null) {
                if (leftName == null && rightName == null) {
                    return compareId(left, right);
                }
                return leftName == null ? 1 : -1;
            }
            int result = collator.compare(leftName, rightName);
            return result != 0 ? result : compareId(left, right);
        };
    }

    private int compareId(TreeNode left, TreeNode right) {
        String leftId = left.getId();
        String rightId = right.getId();
        if (leftId == null || rightId == null) {
            return leftId == null ? (rightId == null ? 0 : 1) : -1;
        }
        return leftId.compareTo(rightId);
    }

    public List<TreeNode> build(List<TreeNode> flatNodes) {
        if (flatNodes == null || flatNodes.isEmpty()) {
            return new ArrayList<>();
        }

        Map<String, TreeNode> byId = new LinkedHashMap<>();
        for (TreeNode node : flatNodes) {
            if (node.getId() == null || node.getId().isBlank()) {
                throw new IllegalArgumentException("节点 id 不能为空：" + node);
            }
            TreeNode copy = copyShallow(node);
            if (byId.putIfAbsent(copy.getId(), copy) != null) {
                log.warn("重复节点 id={}，保留第一个（{}），忽略后出现的", copy.getId(), byId.get(copy.getId()).getName());
            }
        }

        detectCycle(byId);

        List<TreeNode> roots = new ArrayList<>();
        for (TreeNode node : byId.values()) {
            if (isBlank(node.getParentId())) {
                roots.add(node);
                continue;
            }
            TreeNode parent = byId.get(node.getParentId());
            if (parent == null) {
                log.warn("节点 id={} 的父节点 {} 不存在，按根节点处理", node.getId(), node.getParentId());
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }

        sort(roots);
        return roots;
    }

    /** 每个节点向上走父链，步数超过节点总数说明存在环 */
    private void detectCycle(Map<String, TreeNode> byId) {
        int limit = byId.size() + 1;
        for (TreeNode node : byId.values()) {
            int depth = 0;
            TreeNode current = node;
            while (current != null && !isBlank(current.getParentId())) {
                if (++depth > limit) {
                    throw new IllegalArgumentException("检测到循环引用，涉及节点 id=" + node.getId());
                }
                current = byId.get(current.getParentId());
            }
        }
    }

    private void sort(List<TreeNode> nodes) {
        nodes.sort(byName());
        for (TreeNode node : nodes) {
            if (!node.getChildren().isEmpty()) {
                sort(node.getChildren());
            }
        }
    }

    static TreeNode copyShallow(TreeNode source) {
        return new TreeNode(source.getId(), source.getName(), source.getType(), source.getParentId());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
