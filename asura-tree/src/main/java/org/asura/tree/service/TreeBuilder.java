package org.asura.tree.service;

import lombok.extern.slf4j.Slf4j;
import org.asura.tree.domain.TreeNode;
import org.springframework.stereotype.Component;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 扁平列表 -> 多根树。
 *
 * 生产数据里常见的三种脏情况这里都处理了：
 * 1. 父节点不存在（数据被删了一半）：该节点按根节点保留，不丢数据；
 * 2. 重复 id：保留第一个并告警，不让 toMap 抛 IllegalStateException；
 * 3. 父子互相引用成环：直接抛异常，否则任何一次遍历都会栈溢出；
 * 4. 链虽不成环、但深到几千层：同样抛异常（见 {@link #DEFAULT_MAX_DEPTH}）。
 */
@Slf4j
@Component
public class TreeBuilder {

    /**
     * 树的深度上限（边数，单个根节点为 0）。
     *
     * <p>只挡环是不够的：一条 5000 层的直链没有环，{@code detectCycle} 会放行，
     * 紧接着 {@code sort} 按层递归就在 5000 层处 {@code StackOverflowError}——
     * {@code StackOverflowError} 是 {@code Error} 不是 {@code Exception}，
     * {@code @ExceptionHandler(Exception.class)} 接不住，一个脏数据就能打掉请求线程。
     *
     * <p>64 层对组织架构（一般 &lt; 20）、目录树（&lt; 50）都足够宽，
     * 真超过这个数几乎一定是 parentId 拼错了，早失败比栈溢出好排查。
     */
    static final int DEFAULT_MAX_DEPTH = 64;

    private final int maxDepth;

    public TreeBuilder() {
        this(DEFAULT_MAX_DEPTH);
    }

    TreeBuilder(int maxDepth) {
        this.maxDepth = maxDepth;
    }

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

    /**
     * 名称完全相同时按 id 兜底，保证排序结果稳定（否则同名兄弟的先后取决于入参顺序）。
     *
     * <p>这里不判 id 为空：能走到排序的节点，id 已经在 {@link #build} 入口校验过非空，
     * 再写一遍 null 分支就是永远执行不到的死代码。
     */
    private int compareId(TreeNode left, TreeNode right) {
        return left.getId().compareTo(right.getId());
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

        checkDepth(byId);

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

    /**
     * 顺带把环、深度一起算掉：每个节点向上走父链，走过的深度记进 {@code depthOf}，
     * 之后遇到同一节点直接取缓存。
     *
     * <p>改前是"每个节点都从自己一路走到根"，复杂度 O(n × 深度)——一条 1 万层的直链要走 5000 万步。
     * 现在每个节点最多入链一次，整体 O(n)。
     *
     * <p>环用"本次路径集合"判断，不用"步数超过总数"：后者在链上每步都要重建计数，
     * 而且真有环时也要绕满整整一圈才报错。
     */
    private void checkDepth(Map<String, TreeNode> byId) {
        Map<String, Integer> depthOf = new HashMap<>(byId.size() * 2);
        int deepest = 0;

        for (String start : byId.keySet()) {
            if (depthOf.containsKey(start)) {
                continue;
            }
            List<String> path = new ArrayList<>();
            Set<String> onPath = new HashSet<>();
            String current = start;
            int base;

            while (true) {
                Integer known = depthOf.get(current);
                if (known != null) {
                    // 走到已知深度的节点：path 末端挂在它下面
                    base = known + 1;
                    break;
                }
                if (!onPath.add(current)) {
                    throw new IllegalArgumentException("检测到循环引用，涉及节点 id=" + current);
                }
                path.add(current);
                String parentId = byId.get(current).getParentId();
                if (isBlank(parentId) || !byId.containsKey(parentId)) {
                    // 自己就是根，或父节点不存在（会被当成根）
                    base = 0;
                    break;
                }
                current = parentId;
            }

            for (int i = path.size() - 1; i >= 0; i--) {
                int value = i == path.size() - 1 ? base : depthOf.get(path.get(i + 1)) + 1;
                depthOf.put(path.get(i), value);
                if (value > deepest) {
                    deepest = value;
                }
            }
        }

        if (deepest > maxDepth) {
            throw new IllegalArgumentException("树的最大深度 " + deepest + " 超过上限 " + maxDepth
                    + "，请检查 parentId 是否自引用或拼错");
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
