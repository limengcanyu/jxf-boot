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
    EXCEPTION;

    /**
     * 是否终态。
     *
     * <p>放在枚举上而不是散在调用方：投影层（拒绝新轨迹）与接口层（拒绝给已签收运单发提醒）
     * 都要问同一个问题，各写一遍 {@code == DELIVERED} 迟早有一处漏改。</p>
     */
    public boolean isTerminal() {
        return this == DELIVERED;
    }
}
