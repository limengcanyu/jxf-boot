package org.asura.skywalking.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import org.asura.skywalking.support.PageSupport;

import java.util.List;

/**
 * 分页响应。
 *
 * <p>{@code pages} 的计算原来写 {@code (int) Math.ceil((double) total / pageSize)}：
 * {@code pageSize=0} 时 {@code total/0} 是 {@code Infinity}，强转成 int 得到
 * {@code 2147483647}——实测 {@code ?pageSize=0} 返回 {@code "pages":2147483647}。
 * 现在统一走 {@link PageSupport#pageCount}，size 非正回 0。
 */
@Schema(description = "分页响应")
public record PageResponse<T>(
        @Schema(description = "当前页数据") List<T> data,
        @Schema(description = "页码，从 1 开始") Integer pageNum,
        @Schema(description = "每页数量") Integer pageSize,
        @Schema(description = "总记录数") Long total,
        @Schema(description = "总页数") Integer pages) {

    public static <T> PageResponse<T> of(List<T> data, int pageNum, int pageSize, long total) {
        return new PageResponse<>(data, pageNum, pageSize, total, PageSupport.pageCount(total, pageSize));
    }
}
