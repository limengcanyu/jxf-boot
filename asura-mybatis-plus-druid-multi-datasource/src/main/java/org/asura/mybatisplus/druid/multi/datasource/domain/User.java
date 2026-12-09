package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.time.Instant;

/**
 * 用户，住在用户库。
 *
 * @param orderCount 该用户成功下单次数，跨库操作时靠它演示补偿
 */
public record User(Long id, String username, String displayName, int orderCount, Instant createdAt) {

    public User {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username 不能为空");
        }
        if (orderCount < 0) {
            throw new IllegalArgumentException("orderCount 不能为负数");
        }
    }

    public User withOrderCount(int newOrderCount) {
        return new User(id, username, displayName, newOrderCount, createdAt);
    }
}
