package org.asura.tree.service;

import org.asura.tree.domain.TreeNode;

import java.util.List;

/**
 * 演示数据：三个根节点，其中两个带两层子节点。
 *
 * <p>刻意放了 {folder, template, file, checklist, risk} 五种类型：既有 type 叫 folder 的容器，
 * 也有带子节点但 type 不是 folder 的情况——后者是剪枝逻辑最容易出错的输入。
 */
public final class TreeDemoData {

    private TreeDemoData() {
    }

    public static List<TreeNode> flat() {
        return List.of(
                new TreeNode("root01", "根节点01", "folder", null),
                new TreeNode("folder01", "文件夹01", "folder", "root01"),
                new TreeNode("folder0101", "文件夹0101", "folder", "folder01"),
                new TreeNode("template01", "模版01", "template", "folder01"),
                new TreeNode("file01", "文件01", "file", "folder01"),

                new TreeNode("root02", "根节点02", "folder", null),
                new TreeNode("folder02", "文件夹02", "folder", "root02"),
                new TreeNode("folder0201", "文件夹0201", "folder", "folder02"),
                new TreeNode("checklist02", "检查单02", "checklist", "folder02"),
                new TreeNode("risk01", "风险01", "risk", "folder02"),

                new TreeNode("root03", "根节点03", "file", null)
        );
    }
}
