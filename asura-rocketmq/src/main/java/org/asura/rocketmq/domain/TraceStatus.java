package org.asura.rocketmq.domain;

/**
 * 运单轨迹状态。顺序消费保证同一运单的状态只会沿着枚举顺序往后推进。
 */
public enum TraceStatus {

    /** 已揽收。 */
    PICKED_UP,

    /** 运输中。 */
    IN_TRANSIT,

    /** 派送中。 */
    OUT_FOR_DELIVERY,

    /** 已签收，终态。 */
    DELIVERED,

    /** 异常，需要人工介入。 */
    EXCEPTION
}
