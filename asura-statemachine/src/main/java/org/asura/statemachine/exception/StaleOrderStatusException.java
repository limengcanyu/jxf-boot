package org.asura.statemachine.exception;

import org.asura.statemachine.domain.OrderStatus;
import org.springframework.http.HttpStatus;

/**
 * 落地时发现订单状态已经不是本次流转读到的那个——期间被别的请求/实例推进过。
 * <p>
 * 正常路径（单实例 + 分段锁）走不到这里；出现即说明"读到的状态"与"写回的状态"不是同一时刻的快照，
 * 常见于多实例部署、或绕过服务直接改库。此时必须拒绝落地，而不是把新状态盖到别人的结果上。
 */
public class StaleOrderStatusException extends OrderException {

    private final String orderId;
    private final OrderStatus expected;
    private final OrderStatus actual;

    public StaleOrderStatusException(String orderId, OrderStatus expected, OrderStatus actual) {
        super(HttpStatus.CONFLICT,
                "订单 " + orderId + " 的状态已被并发修改：本次基于 " + expected + " 推进，当前已是 " + actual);
        this.orderId = orderId;
        this.expected = expected;
        this.actual = actual;
    }

    public String getOrderId() {
        return orderId;
    }

    public OrderStatus getExpected() {
        return expected;
    }

    public OrderStatus getActual() {
        return actual;
    }

    @Override
    public String getTitle() {
        return "状态已被并发修改";
    }
}