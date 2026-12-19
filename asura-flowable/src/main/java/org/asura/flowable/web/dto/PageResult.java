package org.asura.flowable.web.dto;

import java.util.List;

/**
 * 统一分页返回体。
 *
 * <p>页码从 1 开始。Flowable 的 listPage(offset, count) 用的是偏移量，
 * 换算只在一个地方做，别散落到每个查询里。
 */
public record PageResult<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {

    public static <T> PageResult<T> of(List<T> content, long totalElements, int page, int size) {
        int totalPages = (int) Math.ceil((double) totalElements / size);
        return new PageResult<>(content, page, size, totalElements, totalPages,
                page <= 1, page >= totalPages);
    }

    /**
     * 页码换偏移量。用 long 算完再夹回 int：
     * {@code page=Integer.MAX_VALUE, size=100} 时 int 乘法溢出成负数，
     * 引擎拿到负的 firstResult 会抛异常，接口莫名其妙 500——其实只是页码离谱，该返回空页。
     */
    public static int offset(int page, int size) {
        long offset = ((long) page - 1) * size;
        return (int) Math.min(Math.max(offset, 0), Integer.MAX_VALUE);
    }

    /** 分页参数校验：页码从 1 开始，单页上限 100 条，防止一次拉全表。 */
    public static void requireValid(int page, int size) {
        if (page < 1) {
            throw new IllegalArgumentException("page 必须大于等于 1，当前 " + page);
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size 必须在 1 到 100 之间，当前 " + size);
        }
    }
}
