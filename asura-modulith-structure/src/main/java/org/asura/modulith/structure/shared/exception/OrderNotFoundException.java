package org.asura.modulith.structure.shared.exception;

/**
 * 订单不存在 → 404。
 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(long orderId) {
        super("订单不存在：" + orderId);
    }
}
