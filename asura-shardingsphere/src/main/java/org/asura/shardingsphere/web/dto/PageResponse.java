package org.asura.shardingsphere.web.dto;

import java.util.List;

import org.asura.shardingsphere.domain.PageResult;

/**
 * 分页响应体。
 */
public record PageResponse<T>(List<T> records, long total, long current, long size, long pages) {

    public static <T> PageResponse<T> from(PageResult<T> page) {
        return new PageResponse<>(page.records(), page.total(), page.current(), page.size(), page.pages());
    }
}
