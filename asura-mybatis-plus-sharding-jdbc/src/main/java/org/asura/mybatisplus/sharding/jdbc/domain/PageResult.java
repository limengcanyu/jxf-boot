package org.asura.mybatisplus.sharding.jdbc.domain;

import java.util.List;

/**
 * 分页结果。刻意不把 MyBatis-Plus 的 {@code IPage} 暴露到领域层，
 * 否则换掉持久化框架时整个上层都要跟着改。
 */
public record PageResult<T>(List<T> records, long total, long current, long size) {

    public PageResult {
        records = List.copyOf(records);
        if (total < 0) {
            throw new IllegalArgumentException("total 不能为负");
        }
        if (current < 1 || size < 1) {
            throw new IllegalArgumentException("current 与 size 必须大于 0");
        }
    }

    public long pages() {
        // size 在构造器里已经要求 >= 1，这里不需要再判 0（那是一个永远走不到的分支）
        return (total + size - 1) / size;
    }
}
