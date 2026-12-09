package org.asura.pulsar.domain;

/**
 * 订单事件类型。
 *
 * <p>状态机是 {@code CREATED → PAID → SHIPPED}，任何阶段都可以被 {@code CANCELLED} 终结。
 * 状态机放在消费端而不是发送端，是因为 topic 里的消息可能来自别的系统，
 * 生产端的校验挡不住别人写的脏数据。</p>
 */
public enum OrderEventType {

    CREATED(true),
    PAID(true),
    SHIPPED(false),
    CANCELLED(true);

    private final boolean amountRequired;

    OrderEventType(boolean amountRequired) {
        this.amountRequired = amountRequired;
    }

    /**
     * 该事件是否必须带正数金额。{@code SHIPPED} 只是状态推进，不涉及金额。
     */
    public boolean amountRequired() {
        return amountRequired;
    }
}