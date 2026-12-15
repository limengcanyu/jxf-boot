package org.asura.tree.service;

import org.asura.tree.domain.TreeCriteria;
import org.asura.tree.domain.TreeNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 查询语义：条件组合、文件夹路径保留、结果与源数据隔离。
 */
class TreeQueryServiceTest {

    private final TreeQueryService service = new TreeQueryService(new TreeBuilder());

    @Test
    @DisplayName("无条件返回完整的多根树")
    void returnsWholeForestWithoutCriteria() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), null);

        assertThat(result).extracting(TreeNode::getId).containsExactly("root01", "root02", "root03");
    }

    @Test
    @DisplayName("名称为空串等价于无条件")
    void treatsBlankAsEmpty() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), TreeCriteria.of("  ", "", " "));

        assertThat(result).hasSize(3);
    }

    @Test
    @DisplayName("名称模糊匹配时保留父级路径")
    void keepsAncestorsWhenFilteringByName() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), TreeCriteria.of("检查单", null, null));

        assertThat(result).hasSize(1);
        TreeNode root = result.get(0);
        assertThat(root.getId()).isEqualTo("root02");
        assertThat(root.getChildren()).extracting(TreeNode::getId).containsExactly("folder02");
        assertThat(root.getChildren().get(0).getChildren()).extracting(TreeNode::getId).containsExactly("checklist02");
    }

    @Test
    @DisplayName("按类型过滤，非文件夹节点只保留命中的")
    void filtersByType() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), TreeCriteria.of(null, null, "file"));

        // root03 本身是 file；root01 下只留 file01，中间的 folder 因有命中后代被保留
        assertThat(result).extracting(TreeNode::getId).containsExactly("root01", "root03");
        TreeNode root01 = result.get(0);
        assertThat(root01.getChildren()).extracting(TreeNode::getId).containsExactly("folder01");
        assertThat(root01.getChildren().get(0).getChildren()).extracting(TreeNode::getId).containsExactly("file01");
    }

    @Test
    @DisplayName("指定 folderId 只返回该子树")
    void returnsSubtreeForFolder() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), TreeCriteria.of(null, "folder01", null));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("folder01");
        assertThat(result.get(0).getChildren()).extracting(TreeNode::getId)
                .containsExactly("template01", "file01", "folder0101");
    }

    @Test
    @DisplayName("folderId + name 时文件夹保留、子节点按名称过滤")
    void filtersChildrenUnderFolder() {
        List<TreeNode> result = service.query(TreeDemoData.flat(), TreeCriteria.of("模版", "folder01", null));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("folder01");
        assertThat(result.get(0).getChildren()).extracting(TreeNode::getId).containsExactly("template01");
    }

    @Test
    @DisplayName("folderId 不存在返回空结果")
    void returnsEmptyForUnknownFolder() {
        assertThat(service.query(TreeDemoData.flat(), TreeCriteria.of(null, "not-exists", null))).isEmpty();
    }

    @Test
    @DisplayName("返回的是深拷贝，改结果不影响源数据")
    void returnsDetachedCopy() {
        List<TreeNode> source = TreeDemoData.flat();
        List<TreeNode> result = service.query(source, null);

        result.get(0).setName("被改掉的名字");

        assertThat(source).filteredOn(n -> n.getId().equals("root01"))
                .extracting(TreeNode::getName).containsExactly("根节点01");
    }

    @Test
    @DisplayName("非 folder 类型的容器下有命中子节点时必须保留，否则整棵子树被丢")
    void keepsNonFolderContainerWhenDescendantMatches() {
        List<TreeNode> flat = List.of(
                new TreeNode("root01", "根节点01", "folder", null),
                new TreeNode("plan01", "计划01", "plan", "root01"),
                new TreeNode("file01", "文件01", "file", "plan01"));

        List<TreeNode> result = service.query(flat, TreeCriteria.of(null, null, "file"));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("root01");
        assertThat(result.get(0).getChildren()).extracting(TreeNode::getId).containsExactly("plan01");
        assertThat(result.get(0).getChildren().get(0).getChildren())
                .extracting(TreeNode::getId).containsExactly("file01");
    }

    @Test
    @DisplayName("folderId 存在但子树里一个都没命中时返回空，而不是返回一个空壳文件夹")
    void returnsEmptyWhenFolderSubtreeHasNoMatch() {
        List<TreeNode> result = service.query(TreeDemoData.flat(),
                TreeCriteria.of("根本不存在的名字", "folder01", null));

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("名称缺失的节点在按名称过滤时不命中，且不会抛 NPE")
    void nullNameNeverMatchesNameFilter() {
        List<TreeNode> flat = List.of(
                new TreeNode("root01", null, "folder", null),
                new TreeNode("file01", "文件01", "file", "root01"));

        List<TreeNode> result = service.query(flat, TreeCriteria.of("文件", null, null));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("root01");
        assertThat(result.get(0).getChildren()).extracting(TreeNode::getId).containsExactly("file01");
    }

    @Test
    @DisplayName("纯空白的条件被当成没传，不会把整棵树过滤成空")
    void blankConditionIsTrimmedToNull() {
        List<TreeNode> result = service.query(TreeDemoData.flat(),
                TreeCriteria.of("   ", "folder01", null));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("folder01");
    }
}
