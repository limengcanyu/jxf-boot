package org.asura.ddd.structure.shared.model;

import java.util.List;
import java.util.function.Function;

/**
 * 分页结果。
 * <p>
 * 领域与接口层不认识 MyBatis-Plus 的 {@code IPage}：分页是持久化细节，
 * 让它出现在应用服务签名里，等于把 ORM 焊死在上层，换实现就要改一片调用方。
 *
 * @param items 当前页数据
 * @param page  页码，从 1 开始
 * @param size  每页条数
 * @param total 总条数
 */
public record PageResult<T>(List<T> items, int page, int size, long total) {

    public PageResult {
        items = List.copyOf(items);
    }

    public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
        java.util.List<R> mapped = items.stream().<R>map(mapper).toList();
        return new PageResult<>(mapped, page, size, total);
    }
}
