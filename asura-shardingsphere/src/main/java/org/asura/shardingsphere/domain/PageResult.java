package org.asura.shardingsphere.domain;

import java.util.List;

/**
 * 分页结果，total 由各分片归并得到。
 */
public record PageResult<T>(List<T> records, long total, long current, long size) {

    public PageResult {
        if (current < 1) {
            throw new IllegalArgumentException("页码从 1 开始");
        }
        if (size < 1) {
            throw new IllegalArgumentException("每页条数必须为正");
        }
    }

    /**
     * 总页数。size 在构造时已保证 ≥ 1，不需要再判 0。
     */
    public long pages() {
        return (total + size - 1) / size;
    }
}
