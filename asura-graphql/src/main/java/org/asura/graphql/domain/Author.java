package org.asura.graphql.domain;

/**
 * 作者。
 *
 * <p>用 record 是因为它同时要当 {@code @BatchMapping} 返回的 {@code Map} 的 key：
 * record 自带 equals/hashCode，父对象能按值匹配回各自的子列表。
 * 用可变 POJO 就得手写 equals，漏一个字段就会出现"作者的书串到别人名下"。
 */
public record Author(String id, String name, String country) {

    public Author {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("作者 id 不能为空");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("作者姓名不能为空");
        }
    }
}
