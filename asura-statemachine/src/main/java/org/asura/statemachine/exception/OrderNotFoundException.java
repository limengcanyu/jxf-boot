package org.asura.statemachine.exception;

import org.springframework.http.HttpStatus;

public class OrderNotFoundException extends OrderException {

    private final String orderId;

    public OrderNotFoundException(String orderId) {
        super(HttpStatus.NOT_FOUND, "订单不存在：" + orderId);
        this.orderId = orderId;
    }

    public String getOrderId() {
        return orderId;
    }

    @Override
    public String getTitle() {
        return "订单不存在";
    }
}