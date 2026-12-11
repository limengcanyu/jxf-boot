package org.asura.tree.domain;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * 树节点。只用 @Getter/@Setter，不生成 equals/hashCode：
 * 节点有自引用结构，默认 equals 会递归整个子树，遇到环直接栈溢出。
 *
 * <p>{@code toString} 也是手写的（只打自身四个字段，不带 children）：
 * Lombok 的 {@code @ToString} 会级联输出整棵子树，日志里一条节点信息能刷屏几百行。
 */
@Getter
@Setter
public class TreeNode {

    private String id;
    private String name;
    /**
     * 业务类型：folder / file / plan ... 由使用方自定义。
     *
     * <p>注意它不代表"有没有子节点"：plan、checklist 这类类型同样可以挂子节点。
     * 剪枝时按"有没有保留的子孙"判断容器，不要按 type 判断（详见 {@code TreeQueryService#filter}）。
     */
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

    @Override
    public String toString() {
        return "TreeNode{id='" + id + "', name='" + name + "', type='" + type + "', parentId='" + parentId + "'}";
    }
}
