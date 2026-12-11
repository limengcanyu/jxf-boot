package org.asura.skywalking.support;

import java.util.List;

/**
 * 分页下标。
 *
 * <p>整改前 {@code MyUserServiceImpl.queryUsers} 里直接
 * {@code allUsers.subList((pageNum - 1) * pageSize, Math.min(from + pageSize, size))}：
 * <ul>
 *   <li>{@code pageNum=999} → {@code subList(9980, 1)} → 500；</li>
 *   <li>{@code pageNum=0} → {@code subList(-10, 0)} → 500；</li>
 *   <li>{@code (pageNum - 1) * pageSize} 用 int 算，页码极大时溢出成负数。</li>
 * </ul>
 * 页码越界本来是正常请求，这里统一 clamp，用 {@code long} 计算避免溢出。
 */
public final class PageSupport {

    private PageSupport() {
    }

    /** 取一页元素，越界返回空列表；页码小于 1 按第一页 */
    public static <T> List<T> slice(List<T> list, int page, int size) {
        long from = (long) (Math.max(page, 1) - 1) * size;
        if (size <= 0 || from >= list.size()) {
            return List.of();
        }
        long to = Math.min(from + size, list.size());
        return list.subList((int) from, (int) to);
    }

    /** 总页数；size 非正时返回 0，避免除零得到 {@code Integer.MAX_VALUE} */
    public static int pageCount(long total, int size) {
        if (size <= 0) {
            return 0;
        }
        return (int) ((total + size - 1) / size);
    }
}
