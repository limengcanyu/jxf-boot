package org.asura.sse.service.exception;

/**
 * 订单不存在。
 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(String orderNo) {
        super("订单不存在：" + orderNo);
    }
}