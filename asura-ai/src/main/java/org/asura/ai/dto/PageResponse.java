package org.asura.ai.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 分页响应类
 */
public class PageResponse<T> {

    /**
     * 单页上限。再大就不像分页了，而且一次可能把整表拖进内存。
     */
    public static final int MAX_PAGE_SIZE = 200;

    private List<T> content;
    private long totalElements;
    private int totalPages;
    private int pageNumber;
    private int pageSize;

    /**
     * 默认无参构造函数，用于JSON序列化
     */
    public PageResponse() {
        this.content = new ArrayList<>();
    }

    /**
     * 带参数构造函数
     */
    public PageResponse(List<T> content, long totalElements, int pageNumber, int pageSize) {
        this.content = content != null ? content : new ArrayList<>();
        this.totalElements = totalElements;
        this.pageNumber = pageNumber;
        this.pageSize = pageSize;
        this.totalPages = pageSize > 0 ? (int) Math.ceil((double) totalElements / pageSize) : 0;
    }

    /**
     * 校验分页参数，不合法直接抛 IllegalArgumentException（由全局异常处理翻成 400）。
     *
     * <p>分页参数是外部可控的整数，几乎所有的"分页接口 500"都出在这两条上：
     * ① 负数页码被当成数组下标或 SQL offset，前者 {@code IndexOutOfBoundsException}、
     * 后者是 SQL 语法错误；② {@code page * size} 用 int 相乘，页号稍大就溢出成负 offset。
     * @param page 页码，从 0 开始
     * @param size 每页数量
     */
    public static void requireValidPage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("页码不能为负：page=" + page);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页数量必须在 1.." + MAX_PAGE_SIZE + " 之间：size=" + size);
        }
    }

    /**
     * 偏移量。用 long 相乘，避免 {@code page * size} 溢出后变成负 offset。
     * @param page 页码，从 0 开始
     * @param size 每页数量
     * @return 偏移量
     */
    public static long offsetOf(int page, int size) {
        return (long) page * size;
    }

    public List<T> getContent() {
        return content;
    }

    public void setContent(List<T> content) {
        this.content = content;
    }

    public long getTotalElements() {
        return totalElements;
    }

    public void setTotalElements(long totalElements) {
        this.totalElements = totalElements;
    }

    public int getTotalPages() {
        return totalPages;
    }

    public void setTotalPages(int totalPages) {
        this.totalPages = totalPages;
    }

    public int getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(int pageNumber) {
        this.pageNumber = pageNumber;
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }
}