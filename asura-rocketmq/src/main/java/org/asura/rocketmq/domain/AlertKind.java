package org.asura.rocketmq.domain;

/** 告警消费者的两类输入：异常轨迹与超时提醒。 */
public enum AlertKind {

    /** 运单出现异常（EXCEPTION 状态），走 ALERT 标签。 */
    ALERT,

    /** 超时未更新的运单提醒，走 REMINDER 标签并以延迟消息投递。 */
    REMINDER
}
