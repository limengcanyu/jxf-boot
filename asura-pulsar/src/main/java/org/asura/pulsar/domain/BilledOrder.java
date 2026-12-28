package org.asura.pulsar.domain;

import java.math.BigDecimal;
import org.asura.pulsar.exception.OrderEventRejectedException;

/**
 * 记账视图里的订单，由事件流折叠出来。
 *
 * <p>把自己带着 {@code lastSequence} 而不是另外维护一张幂等表，是为了让
 * "判断是否重复 + 折叠状态"这两步在同一个 CAS 里完成（见 {@code BillingProjection} 的
 * {@code compute}）。如果幂等表先推进序号、业务处理再抛异常，那条消息会被后续重投
 * 当成重复直接 ack——失败的消息就静默消失了，比进死信危险得多。</p>
 *
 * <p>折叠规则：金额只在下单时确定（{@code CREATED} 写入订单总额），{@code PAID} 只推进状态、
 * 不重复计入金额。金额是否合法、状态跳转是否合法都在消费端校验——topic 里的消息可能来自别的系统，
 * 生产端的校验挡不住别人写的脏数据。</p>
 */
public record BilledOrder(String orderId, int lastSequence, OrderStatus status, BigDecimal totalAmount) {

    public static BilledOrder initial(String orderId) {
        return new BilledOrder(orderId, 0, OrderStatus.NEW, BigDecimal.ZERO);
    }

    /**
     * 应用一个事件。
     *
     * @return 折叠后的新状态；返回 {@code this} 表示事件序号不大于已处理序号（重复或迟到），应直接 ack 丢弃
     * @throws OrderEventRejectedException 金额或状态跳转不合法
     */
    public BilledOrder apply(OrderEvent event) {
        if (event.sequence() <= lastSequence) {
            return this;
        }
        if (event.type().amountRequired() && (event.amount() == null || event.amount().signum() <= 0)) {
            throw new OrderEventRejectedException(
                    "订单 " + orderId + " 的 " + event.type() + " 事件金额必须为正数，实际 " + event.amount());
        }
        OrderStatus next = nextStatus(event.type());
        BigDecimal amount = event.type() == OrderEventType.CREATED ? event.amount() : totalAmount;
        return new BilledOrder(orderId, event.sequence(), next, amount);
    }

    private OrderStatus nextStatus(OrderEventType type) {
        return switch (type) {
            case CREATED -> {
                if (status != OrderStatus.NEW) {
                    throw illegal(type);
                }
                yield OrderStatus.CREATED;
            }
            case PAID -> {
                if (status != OrderStatus.CREATED) {
                    throw illegal(type);
                }
                yield OrderStatus.PAID;
            }
            case SHIPPED -> {
                if (status != OrderStatus.PAID) {
                    throw illegal(type);
                }
                yield OrderStatus.SHIPPED;
            }
            case CANCELLED -> {
                if (status == OrderStatus.SHIPPED) {
                    throw illegal(type);
                }
                yield OrderStatus.CANCELLED;
            }
        };
    }

    private OrderEventRejectedException illegal(OrderEventType type) {
        return new OrderEventRejectedException(
                "订单 " + orderId + " 当前状态 " + status + " 不接受 " + type + " 事件");
    }
}