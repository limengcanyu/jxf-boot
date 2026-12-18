package org.asura.restful.util;

import java.util.List;

/**
 * 分页下标的唯一出口。
 *
 * <p>整改前两个 service 各写一遍：
 * <pre>
 * int fromIndex = (page - 1) * size;
 * int toIndex = Math.min(fromIndex + size, list.size());
 * list.subList(Math.max(0, fromIndex), toIndex)
 * </pre>
 * 只 clamp 了 {@code fromIndex} 的下界，没管上界。请求
 * {@code GET /users?page=999&size=10}（列表只有 2 条）时
 * {@code fromIndex=9980}、{@code toIndex=0}，{@code subList(9980, 0)} 直接抛
 * {@code IllegalArgumentException: fromIndex(9980) > toIndex(0)}，接口回 500。
 * 翻过最后一页本来是正常操作，不该是服务器错误。
 *
 * <p>另外 {@code (page - 1) * size} 在 {@code page} 极大时（如 21 亿）会整型溢出成负数，
 * 这里用 {@code long} 算再夹到 {@code [0, size]}。
 */
public final class PageSupport {

    private PageSupport() {
    }

    /**
     * 取一页元素，越界时返回空列表
     *
     * @param list 全量数据
     * @param page 页码，从 1 开始
     * @param size 每页条数，小于 1 时没有合法页，直接返回空列表
     */
    public static <T> List<T> slice(List<T> list, int page, int size) {
        // size 为负数时，(page-1)*size 是负的，to 被夹成负数，subList(0, 负数) 会抛
        // IllegalArgumentException 变成 500。controller 上有 @Min(1) 兜着，但这里是公共工具，
        // 内部调用方（比如定时任务、别的 service）传 0 或负数不该炸
        if (size <= 0 || list.isEmpty()) {
            return List.of();
        }
        long from = (long) (Math.max(page, 1) - 1) * size;
        if (from >= list.size()) {
            return List.of();
        }
        long to = Math.min(from + size, list.size());
        return list.subList((int) from, (int) to);
    }
}
