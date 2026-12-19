package org.asura.tree.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 树查询条件，三个字段都是可选的，组合生效。
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TreeCriteria {

    /** 名称模糊匹配，忽略大小写 */
    private String nameKeyword;
    /** 只查该节点及其子树 */
    private String folderId;
    /** 类型精确匹配 */
    private String type;

    public static TreeCriteria of(String nameKeyword, String folderId, String type) {
        return new TreeCriteria(nameKeyword, folderId, type);
    }

    public boolean isEmpty() {
        return isBlank(nameKeyword) && isBlank(folderId) && isBlank(type);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
