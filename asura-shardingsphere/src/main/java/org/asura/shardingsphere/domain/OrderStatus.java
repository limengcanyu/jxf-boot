package org.asura.shardingsphere.domain;

/**
 * 订单状态。
 */
public enum OrderStatus {

    CREATED,
    PAID,
    CANCELLED;

    /**
     * 终态不可再迁移。
     */
    public boolean isFinal() {
        return this == CANCELLED;
    }
}
