package org.asura.camunda.common;

import java.util.List;
import java.util.function.Function;

/**
 * 分页结果。所有列表接口统一用 page/size 从 1 开始，避免 firstResult 语义泄露到前端。
 */
public record PageResult<T>(List<T> items, long total, int page, int size) {

    public static <T> PageResult<T> of(List<T> items, long total, int page, int size) {
        return new PageResult<>(items, total, page, size);
    }

    public static <S, T> PageResult<T> of(List<S> source, long total, int page, int size, Function<S, T> mapper) {
        return new PageResult<>(source.stream().map(mapper).toList(), total, page, size);
    }
}
