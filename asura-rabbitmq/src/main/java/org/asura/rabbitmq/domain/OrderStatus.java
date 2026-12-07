package org.asura.rabbitmq.domain;

/**
 * 订单状态。
 */
public enum OrderStatus {
    /** 已创建，等待库存处理。 */
    CREATED,
    /** 库存已扣减成功。 */
    STOCK_CONFIRMED,
    /** 库存处理失败（最终会进入死信队列，由补偿任务接管）。 */
    STOCK_FAILED
}
