package org.asura.ddd.structure.order.application.dto;

import org.asura.ddd.structure.order.domain.model.ShippingAddress;

import java.util.List;

/** 下单命令。 */
public record PlaceOrderCommand(String userId, ShippingAddress shippingAddress, List<OrderLineCommand> lines) {
}
