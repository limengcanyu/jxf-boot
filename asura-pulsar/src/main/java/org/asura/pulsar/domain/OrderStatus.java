package org.asura.pulsar.domain;

/**
 * 订单在记账视图里的状态。
 */
public enum OrderStatus {

    /** 还没收到任何事件。 */
    NEW,
    CREATED,
    PAID,
    SHIPPED,
    CANCELLED
}