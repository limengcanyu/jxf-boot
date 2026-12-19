package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;

/**
 * 订单领域对象与持久化对象互转。
 */
public final class OrderConverter {

    private OrderConverter() {
    }

    public static Order toDomain(OrderEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Order(entity.getOrderId(), entity.getUserId(), entity.getOrderNo(), entity.getAmount(),
                statusOf(entity), entity.getCreatedAt());
    }

    /**
     * 库里的 status 是自由文本（分片/加密都会原样往返），脏值不能直接 {@code valueOf}：
     * 那样抛出来的只有一句 {@code No enum constant}，看不出是哪条订单；null 更是直接 NPE。
     * 包成带 id 与原始取值的异常，排障时能直接定位到行。
     */
    private static OrderStatus statusOf(OrderEntity entity) {
        String raw = entity.getStatus();
        if (raw == null) {
            throw new IllegalStateException("订单 " + entity.getOrderId() + " 的状态为空");
        }
        try {
            return OrderStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("订单 " + entity.getOrderId() + " 的状态非法：" + raw, e);
        }
    }

    public static OrderEntity toEntity(Order order) {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(order.id());
        entity.setUserId(order.userId());
        entity.setOrderNo(order.orderNo());
        entity.setAmount(order.amount());
        entity.setStatus(order.status().name());
        entity.setCreatedAt(order.createdAt());
        return entity;
    }
}
