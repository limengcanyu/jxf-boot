package org.asura.postgresql.support;

import java.util.List;

/**
 * 分页结果。不直接把 MyBatis-Plus 的 {@code Page} 丢给前端：它带 {@code orders}/{@code optimizeCountSql}
 * 等内部字段，序列化出去既啰嗦又会暴露实现细节。
 *
 * @param records 当前页数据
 * @param total   总条数
 * @param page    当前页码，从 1 开始
 * @param size    每页条数
 */
public record PageResult<T>(List<T> records, long total, long page, long size) {

    public static <T> PageResult<T> of(List<T> records, long total, long page, long size) {
        return new PageResult<>(records, total, page, size);
    }
}