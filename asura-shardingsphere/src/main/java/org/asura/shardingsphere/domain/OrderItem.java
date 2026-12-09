package org.asura.shardingsphere.domain;

/**
 * 订单项（{@code t_order_item}）。它与 {@code t_order} 在规则里是绑定表：分片键相同，关联查询不会笛卡尔积。
 */
public record OrderItem(Long id, Long orderId, Long userId, String productName, int quantity) {

    public OrderItem {
        if (orderId == null || orderId <= 0) {
            throw new IllegalArgumentException("订单 ID 必须为正数");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("用户 ID 必须为正数");
        }
        if (productName == null || productName.isBlank()) {
            throw new IllegalArgumentException("商品名不能为空");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("数量必须为正数");
        }
    }

    public static OrderItem create(Long orderId, Long userId, String productName, int quantity) {
        return new OrderItem(null, orderId, userId, productName, quantity);
    }

    public OrderItem withId(Long newId) {
        return new OrderItem(newId, orderId, userId, productName, quantity);
    }
}
