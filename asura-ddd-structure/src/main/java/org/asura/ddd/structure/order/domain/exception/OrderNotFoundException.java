package org.asura.ddd.structure.order.domain.exception;

import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;

public class OrderNotFoundException extends ResourceNotFoundException {

    public OrderNotFoundException(String orderId) {
        super("订单不存在：" + orderId);
    }
}
