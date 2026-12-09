package org.asura.mybatisplus.sharding.jdbc.web.dto;

import java.util.List;
import java.util.function.Function;

import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;

public record PageResponse<T>(List<T> records, long total, long current, long size, long pages) {

    public static <D, R> PageResponse<R> from(PageResult<D> page, Function<D, R> mapper) {
        return new PageResponse<>(page.records().stream().map(mapper).toList(),
                page.total(), page.current(), page.size(), page.pages());
    }
}
