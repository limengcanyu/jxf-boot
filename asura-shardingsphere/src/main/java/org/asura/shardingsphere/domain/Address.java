package org.asura.shardingsphere.domain;

/**
 * 收货地址（{@code t_address}）。在分库分表规格里它被配成广播表：写一份、每个物理库各落一条。
 */
public record Address(Long id, Long userId, String detail) {

    public Address {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("用户 ID 必须为正数");
        }
        if (detail == null || detail.isBlank()) {
            throw new IllegalArgumentException("地址不能为空");
        }
    }

    public static Address create(Long userId, String detail) {
        return new Address(null, userId, detail);
    }

    public Address withId(Long newId) {
        return new Address(newId, userId, detail);
    }
}
