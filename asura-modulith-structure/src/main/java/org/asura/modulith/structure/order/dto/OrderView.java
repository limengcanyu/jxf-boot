package org.asura.modulith.structure.order.dto;

import org.asura.modulith.structure.order.OrderRecord;
import org.asura.modulith.structure.order.OrderStatus;

/**
 * 订单视图。
 */
public record OrderView(long orderId, long userId, long productId, int quantity,
                        OrderStatus status, String rejectReason) {

    public static OrderView from(OrderRecord record) {
        return new OrderView(record.id(), record.userId(), record.productId(), record.quantity(),
                record.status(), record.rejectReason());
    }
}
