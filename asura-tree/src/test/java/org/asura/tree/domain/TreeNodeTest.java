package org.asura.tree.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 节点的两个手工实现点：无参构造器与 toString。
 *
 * <p>都不是"有没有都行"的装饰：无参构造器是 Jackson（以及调用方 `new` 后逐字段 set）的前提；
 * toString 手写是为了只打自身字段——Lombok 的 `@ToString` 会级联整棵子树，一条日志能刷屏几百行。
 */
class TreeNodeTest {

    @Test
    @DisplayName("无参构造器给出空 children，不会让调用方拿到 null 列表")
    void defaultConstructorStartsWithEmptyChildren() {
        TreeNode node = new TreeNode();

        assertThat(node.getChildren()).isNotNull().isEmpty();
        assertThat(node.getId()).isNull();
    }

    @Test
    @DisplayName("toString 只打自身四个字段，不级联子树")
    void toStringDoesNotCascadeChildren() {
        TreeNode parent = new TreeNode("p1", "父", "folder", null);
        parent.getChildren().add(new TreeNode("c1", "子", "file", "p1"));

        assertThat(parent.toString())
                .isEqualTo("TreeNode{id='p1', name='父', type='folder', parentId='null'}")
                .doesNotContain("c1");
    }
}