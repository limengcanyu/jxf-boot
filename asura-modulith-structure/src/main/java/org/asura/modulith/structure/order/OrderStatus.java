package org.asura.modulith.structure.order;

/**
 * 订单状态。PENDING 是"等库存结果"的中间态。
 */
public enum OrderStatus {

    /** 已创建，等库存确认。 */
    PENDING,
    /** 库存已锁定。 */
    CONFIRMED,
    /** 库存不足，已拒绝。 */
    REJECTED
}
