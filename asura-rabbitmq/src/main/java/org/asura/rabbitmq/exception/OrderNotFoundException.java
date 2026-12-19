package org.asura.rabbitmq.exception;

/**
 * 订单不存在。
 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(String orderId) {
        super("订单不存在: " + orderId);
    }
}
