package org.asura.pulsar.support.exception;

/**
 * 查不到订单的记账视图。常见原因是事件刚发出、billing 订阅还没消费到——
 * 这也是为什么发布接口返回 202 而不是 200。
 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(String orderId) {
        super("订单 " + orderId + " 尚无记账视图，事件可能仍在队列中");
    }
}