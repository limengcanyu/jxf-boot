package org.asura.tree.domain;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * 树节点。只用 @Getter/@Setter，不生成 equals/hashCode：
 * 节点有自引用结构，默认 equals 会递归整个子树，遇到环直接栈溢出。
 */
@Getter
@Setter
public class TreeNode {

    private String id;
    private String name;
    /** 业务类型：folder / file / plan ... 由使用方自定义 */
    private String type;
    /** 父节点 id，null 或空串表示根节点 */
    private String parentId;
    private List<TreeNode> children = new ArrayList<>();

    public TreeNode() {
    }

    public TreeNode(String id, String name, String type, String parentId) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.parentId = parentId;
    }

    public boolean isFolder() {
        return "folder".equals(type);
    }

    @Override
    public String toString() {
        return "TreeNode{id='" + id + "', name='" + name + "', type='" + type + "', parentId='" + parentId + "'}";
    }
}
