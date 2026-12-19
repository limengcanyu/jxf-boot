package org.asura.restful.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 分页响应。
 *
 * <p>原来既有静态 {@code of()} 又有一套"半 builder"（{@code PageResponse.builder()} 返回空对象，
 * 每个 setter 返回 {@code this}，最后 {@code build()} 也返回 {@code this}）——
 * 看起来像 builder，其实是可变对象链式调用，谁都能在拿到之后继续改。
 * 现在只有 {@link #of}，不可变。
 */
@Schema(description = "分页响应")
public record PageResponse<T>(
        @Schema(description = "数据列表") List<T> data,
        @Schema(description = "当前页码") Integer page,
        @Schema(description = "每页大小") Integer size,
        @Schema(description = "总记录数") Long total,
        @Schema(description = "总页数") Integer pages) {

    public static <T> PageResponse<T> of(List<T> data, int page, int size, long total) {
        int pages = size <= 0 ? 0 : (int) ((total + size - 1) / size);
        return new PageResponse<>(data, page, size, total, pages);
    }
}
