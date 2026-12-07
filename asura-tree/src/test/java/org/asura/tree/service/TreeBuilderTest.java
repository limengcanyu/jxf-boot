package org.asura.tree.service;

import org.asura.tree.domain.TreeNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 建树对脏数据的容错：孤儿节点、重复 id、环。
 */
class TreeBuilderTest {

    private final TreeBuilder builder = new TreeBuilder();

    @Test
    @DisplayName("按 parentId 挂载子节点，并按名称排序")
    void buildsForestAndSorts() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("r1", "B根", "folder", null),
                new TreeNode("c2", "乙", "file", "r1"),
                new TreeNode("c1", "甲", "file", "r1"),
                new TreeNode("r2", "A根", "folder", "")));

        assertThat(roots).extracting(TreeNode::getId).containsExactly("r2", "r1");
        assertThat(roots.get(1).getChildren()).extracting(TreeNode::getId).containsExactly("c1", "c2");
    }

    @Test
    @DisplayName("父节点不存在的节点按根节点保留，不丢数据")
    void keepsOrphanAsRoot() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("r1", "根", "folder", null),
                new TreeNode("orphan", "孤儿", "file", "missing-parent")));

        assertThat(roots).extracting(TreeNode::getId).containsExactlyInAnyOrder("r1", "orphan");
    }

    @Test
    @DisplayName("重复 id 保留第一个，不抛 IllegalStateException")
    void keepsFirstOnDuplicateId() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("r1", "第一次", "folder", null),
                new TreeNode("r1", "第二次", "folder", null)));

        assertThat(roots).hasSize(1);
        assertThat(roots.get(0).getName()).isEqualTo("第一次");
    }

    @Test
    @DisplayName("父子互相引用成环时直接抛异常")
    void rejectsCycle() {
        assertThatThrownBy(() -> builder.build(List.of(
                new TreeNode("a", "A", "folder", "b"),
                new TreeNode("b", "B", "folder", "a"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("循环引用");
    }

    @Test
    @DisplayName("id 为空直接拒绝")
    void rejectsBlankId() {
        assertThatThrownBy(() -> builder.build(List.of(new TreeNode(" ", "无名", "file", null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("id 不能为空");
    }
}
