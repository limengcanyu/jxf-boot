package org.asura.tree.service;

import org.asura.tree.domain.TreeNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 建树对脏数据的容错：孤儿节点、重复 id、环。
 */
@ExtendWith(OutputCaptureExtension.class)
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

    @Test
    @DisplayName("id 为 null 也是同一类错误，不能落到 NPE")
    void rejectsNullId() {
        assertThatThrownBy(() -> builder.build(List.of(new TreeNode(null, "无名", "file", null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("id 不能为空");
    }

    @Test
    @DisplayName("空列表与 null 都返回空森林，不抛异常")
    void returnsEmptyForNullOrEmptyInput() {
        assertThat(builder.build(null)).isEmpty();
        assertThat(builder.build(List.of())).isEmpty();
    }

    @Test
    @DisplayName("名称都为 null 时按 id 排，结果稳定")
    void sortsNullNamesById() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("b", null, "folder", null),
                new TreeNode("a", null, "folder", null)));

        assertThat(roots).extracting(TreeNode::getId).containsExactly("a", "b");
    }

    @Test
    @DisplayName("名称缺失的节点排在最后，不会因为 null 抛 NPE")
    void putsNullNamedNodesLast() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("n1", null, "folder", null),
                new TreeNode("n2", "甲", "folder", null),
                new TreeNode("n3", "乙", "folder", null)));

        assertThat(roots).extracting(TreeNode::getName).containsExactly("甲", "乙", null);
    }

    @Test
    @DisplayName("缺名节点排在前面时也沉到末尾：比较器的两个方向都要成立")
    void nullNameSinksFromEitherSide() {
        List<TreeNode> nullFirst = builder.build(List.of(
                new TreeNode("n1", null, "folder", null),
                new TreeNode("n2", "甲", "folder", null)));
        assertThat(nullFirst).extracting(TreeNode::getName).containsExactly("甲", null);

        // 反过来放：排序时会以"缺名节点"作左操作数调比较器，走的是另一个分支
        List<TreeNode> nullLast = builder.build(List.of(
                new TreeNode("n2", "甲", "folder", null),
                new TreeNode("n1", null, "folder", null)));
        assertThat(nullLast).extracting(TreeNode::getName).containsExactly("甲", null);
    }

    @Test
    @DisplayName("同名兄弟按 id 升序，顺序不随入参顺序变化")
    void breaksTieBySameNameUsingId() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("r2", "同名", "folder", null),
                new TreeNode("r1", "同名", "folder", null)));

        assertThat(roots).extracting(TreeNode::getId).containsExactly("r1", "r2");
    }

    @Test
    @DisplayName("直链深到 65 层抛异常：不成环也不能放行，否则 sort 递归会 StackOverflowError")
    void rejectsTooDeepChain() {
        java.util.List<TreeNode> flat = new java.util.ArrayList<>();
        flat.add(new TreeNode("n0", "n0", "folder", null));
        for (int i = 1; i <= 65; i++) {
            flat.add(new TreeNode("n" + i, "n" + i, "folder", "n" + (i - 1)));
        }

        assertThatThrownBy(() -> builder.build(flat))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("最大深度 65")
                .hasMessageContaining("上限 64");
    }

    @Test
    @DisplayName("64 层的链仍然放行：上限是上限，不是把正常深树也挡掉")
    void acceptsChainAtLimit() {
        java.util.List<TreeNode> flat = new java.util.ArrayList<>();
        flat.add(new TreeNode("n0", "n0", "folder", null));
        for (int i = 1; i <= 64; i++) {
            flat.add(new TreeNode("n" + i, "n" + i, "folder", "n" + (i - 1)));
        }

        List<TreeNode> roots = builder.build(flat);

        assertThat(roots).hasSize(1);
        // 顺着 children 往下走 64 次，走到最深那个
        TreeNode cursor = roots.get(0);
        int walked = 0;
        while (!cursor.getChildren().isEmpty()) {
            cursor = cursor.getChildren().get(0);
            walked++;
        }
        assertThat(walked).isEqualTo(64);
        assertThat(cursor.getId()).isEqualTo("n64");
    }

    @Test
    @DisplayName("五千层直链不再把栈打爆：报的是能看懂的异常，不是 StackOverflowError")
    void deepChainFailsFastWithoutStackOverflow() {
        java.util.List<TreeNode> flat = new java.util.ArrayList<>();
        flat.add(new TreeNode("n0", "n0", "folder", null));
        for (int i = 1; i < 5000; i++) {
            flat.add(new TreeNode("n" + i, "n" + i, "folder", "n" + (i - 1)));
        }

        assertThatThrownBy(() -> builder.build(flat)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("扁平列表乱序也能算对深度：子节点排在父节点前面时，后到的父节点直接吃缓存")
    void handlesOutOfOrderRows() {
        List<TreeNode> roots = builder.build(List.of(
                new TreeNode("n1", "n1", "folder", "n0"),
                new TreeNode("n2", "n2", "folder", "n1"),
                new TreeNode("n0", "n0", "folder", null)));

        assertThat(roots).hasSize(1);
        assertThat(roots.get(0).getId()).isEqualTo("n0");
        assertThat(roots.get(0).getChildren()).extracting(TreeNode::getId).containsExactly("n1");
        assertThat(roots.get(0).getChildren().get(0).getChildren())
                .extracting(TreeNode::getId).containsExactly("n2");
    }

    // ---------- 下面三条是变异测试（PIT）抓出来的空洞 ----------

    @Test
    @DisplayName("排好序的深链才走缓存分支；乱序的深链同样要撞上限，别只在有序时算对深度")
    void outOfOrderDeepChainStillHitsDepthLimit() {
        // PIT 把 checkDepth 里回填深度的 `depthOf.get(...) + 1` 改成 `- 1`，整套测试仍然全绿。
        // 原因：父节点排在子节点前面时，每条 path 长度都是 1，回填循环走的是 base 分支，
        // 那个 `+ 1` 一次都不执行；只有"子在前、父在后"的乱序输入才会走到它。
        // 而这时候算出来的深度一旦是负的，deepest 永远上不去，超深直链就不会被拦下——
        // 于是 sort 递归到 65 层时 StackOverflowError，报错跟"深度超限"完全无关。
        List<TreeNode> reversed = new java.util.ArrayList<>();
        // n0..n65：66 个节点 = 深度 65，比上限多一层
        for (int i = 65; i >= 0; i--) {
            reversed.add(new TreeNode("n" + i, "n" + i, "folder", i == 0 ? null : "n" + (i - 1)));
        }

        assertThatThrownBy(() -> builder.build(reversed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("最大深度 65");
    }

    @Test
    @DisplayName("空输入返回的空森林必须是可变的：调用方拿到 roots 后往里塞节点是正常用法")
    void emptyResultIsMutable() {
        // PIT 把 `return new ArrayList<>()` 换成 `Collections.emptyList()`，所有测试仍然全绿——
        // 因为 `isEmpty()` 对两者一样。差别在调用方：拿到不可变 List 再 add 会抛
        // UnsupportedOperationException，而且是在业务代码里抛，栈里看不出是这个工具类干的。
        List<TreeNode> roots = builder.build(List.of());

        assertThatCode(() -> roots.add(new TreeNode("late", "后补", "folder", null)))
                .doesNotThrowAnyException();
        assertThat(roots).hasSize(1);
    }

    @Test
    @DisplayName("重复 id 必须留下 warn：被静默丢弃的那个节点，运维只能靠这条日志找")
    void duplicateIdIsLogged(CapturedOutput output) {
        // PIT 把 `putIfAbsent(...) != null` 取反，保留第一个节点的行为不变，测试全绿。
        // 但告警条件反了：正常数据每次都刷一条 warn，真重复时反而不吭声。
        // 这种退化在行为断言里看不见，只能断言日志。
        builder.build(List.of(
                new TreeNode("r1", "第一次", "folder", null),
                new TreeNode("r1", "第二次", "folder", null)));

        assertThat(output).contains("重复节点 id=r1");
    }

    @Test
    @DisplayName("没有重复就一条 warn 都不能有：误报会把真重复淹掉")
    void noDuplicateMeansNoWarning(CapturedOutput output) {
        // 只断言"重复时出现 warn"是杀不死 `!=` → `==` 这个变异的：变异后第一次插入也会打
        // 同一条 warn（消息里带的就是 r1），断言照样通过。必须反向也钉一次——
        // 生产中这条误报是"每插入一个正常节点刷一条重复告警"，真出重复时反而被刷没了。
        builder.build(List.of(
                new TreeNode("r1", "甲", "folder", null),
                new TreeNode("r2", "乙", "folder", null)));

        assertThat(output).doesNotContain("重复节点");
    }
}
