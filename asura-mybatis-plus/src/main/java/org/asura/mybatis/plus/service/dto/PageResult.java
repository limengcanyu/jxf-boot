package org.asura.mybatis.plus.service.dto;

import java.util.List;
import java.util.function.Function;

/**
 * 分页结果。
 * <p>
 * 存在的理由只有一个：不让 MyBatis-Plus 的 {@code IPage} 泄漏到 service 与 web 层。
 * 上层一旦出现 {@code IPage}，换 ORM 或换分页实现时整条链路都要改。
 */
public record PageResult<T>(List<T> items, long page, long size, long total) {

    public PageResult {
        items = List.copyOf(items);
    }

    public long pages() {
        return size <= 0 ? 0 : (total + size - 1) / size;
    }

    public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
        List<R> mapped = items.stream().<R>map(mapper).toList();
        return new PageResult<>(mapped, page, size, total);
    }
}
