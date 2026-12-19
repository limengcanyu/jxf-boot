package org.asura.ddd.structure.order.web.dto;

import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 订单视图：总金额与状态描述都直接给出来，客户端不用再算再映射。 */
public record OrderResponse(String id, String userId, List<OrderLineView> items, AddressView shippingAddress,
                            BigDecimal totalAmount, String status, String statusDescription,
                            Instant createdAt, Instant updatedAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.userId(),
                order.items().stream().map(OrderLineView::from).toList(),
                AddressView.from(order.shippingAddress()),
                order.totalAmount(), order.status().name(), order.status().description(),
                order.createdAt(), order.updatedAt());
    }

    public record OrderLineView(String productId, String productName, BigDecimal unitPrice,
                                int quantity, BigDecimal subtotal) {

        static OrderLineView from(OrderItem item) {
            return new OrderLineView(item.productId(), item.productName(), item.unitPrice(),
                    item.quantity(), item.subtotal());
        }
    }

    public record AddressView(String province, String city, String district, String detail, String zipCode) {

        static AddressView from(ShippingAddress address) {
            return new AddressView(address.province(), address.city(), address.district(),
                    address.detail(), address.zipCode());
        }
    }
}
