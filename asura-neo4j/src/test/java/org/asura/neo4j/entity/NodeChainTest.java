package org.asura.neo4j.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 三级节点链 Node1 → Node2 → Node3 的构造与关系维护。
 *
 * <p>三个类的 `addNodeX` 都是"null 才 new"的写法，错一处的表现不是异常而是
 * **关系静默丢失**：保存时集合为空，图里只有孤立节点，直到读回来才发现只挂上了一个。
 */
@DisplayName("Node1/2/3：三级关系链")
class NodeChainTest {

    @Test
    @DisplayName("Node1/Node2 也要有无参构造：SDN 读节点走的是无参构造 + setter")
    void node1AndNode2NoArgConstructors() {
        Node1 node1 = new Node1();
        Node2 node2 = new Node2();

        assertThat(node1.getName()).isNull();
        assertThat(node1.getId()).isNull();
        assertThat(node1.getNode2s()).isNull();
        assertThat(node2.getName()).isNull();
        assertThat(node2.getNode3s()).isNull();
    }

    @Test
    @DisplayName("Node3 是链尾，只有名字")
    void node3() {
        Node3 empty = new Node3();
        Node3 node3 = new Node3("node3Instance");

        assertThat(empty.getId()).isNull();
        assertThat(empty.getName()).isNull();
        assertThat(node3.getName()).isEqualTo("node3Instance");
        assertThat(node3.getId()).isNull();
    }

    @Test
    @DisplayName("Node2 挂 Node3：首次懒初始化，重复加入去重")
    void node2AddsNode3() {
        Node2 node2 = new Node2("node2a");
        Node3 shared = new Node3("node3Instance");

        node2.addNode3(shared);
        node2.addNode3(shared);

        assertThat(node2.getNode3s()).containsExactly(shared);
    }

    @Test
    @DisplayName("Node1 挂两个 Node2：各自独立，不会互相覆盖")
    void node1AddsTwoNode2() {
        Node1 node1 = new Node1("node1Instance");
        Node2 first = new Node2("node2a");
        Node2 second = new Node2("node2b");

        node1.addNode2(first);
        node1.addNode2(second);

        assertThat(node1.getNode2s()).containsExactlyInAnyOrder(first, second);
        assertThat(first.getNode3s()).as("加 Node2 不应顺带初始化 Node3 集合").isNull();
    }

    @Test
    @DisplayName("setter 覆盖 name，重命名后对象相等性跟着变（图里的更新就是靠这个）")
    void renameChangesIdentity() {
        Node1 node1 = new Node1("旧名称");
        Node1 loaded = new Node1("旧名称");

        assertThat(node1).isEqualTo(loaded);

        loaded.setName("新名称");

        assertThat(loaded).isNotEqualTo(node1);
        assertThat(loaded.getName()).isEqualTo("新名称");
    }

    @Test
    @DisplayName("关系集合参与相等：同名但关系不同即不相等")
    void relationshipBreaksEquality() {
        Node2 left = new Node2("node2a");
        Node2 right = new Node2("node2a");

        right.addNode3(new Node3("node3Instance"));

        assertThat(left).isNotEqualTo(right);
    }
}