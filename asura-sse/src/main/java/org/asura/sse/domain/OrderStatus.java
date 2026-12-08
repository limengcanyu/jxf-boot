package org.asura.sse.domain;

/**
 * 订单状态。前端只关心这几个节点的变化，事件里带上枚举名即可。
 */
public enum OrderStatus {

    CREATED,
    PAID,
    SHIPPED,
    DELIVERED,
    CANCELLED
}