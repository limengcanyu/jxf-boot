package org.asura.pulsar.domain;

import java.math.BigDecimal;
import org.asura.pulsar.support.exception.OrderEventRejectedException;

/**
 * 订单事件，Pulsar 消息体就是它的 JSON 序列化结果。
 *
 * <p>结构校验（谁、第几件事、什么事）放在构造器里——这类错误说明消息本身就是坏的，
 * 没有任何重试价值。业务校验（金额是否为正、状态跳转是否合法）故意留在消费端，
 * 见 {@code BillingProjection}。</p>
 *
 * @param orderId            订单号，同时作为消息 key，保证同一订单落在同一消费者
 * @param sequence           同一订单内的事件序号，从 1 开始严格递增，用于幂等与防倒退
 * @param type               事件类型
 * @param amount             金额，{@code null} 表示不涉及金额（如 SHIPPED）
 * @param occurredAtEpochMilli 事件发生时间（毫秒时间戳）。用 long 而不是 Instant：
 *                           Pulsar 的 JSON schema 用的是客户端自带的 ObjectMapper，
 *                           没有注册 JavaTimeModule，直接传 Instant 会序列化失败
 */
public record OrderEvent(
        String orderId,
        int sequence,
        OrderEventType type,
        BigDecimal amount,
        long occurredAtEpochMilli) {

    public OrderEvent {
        if (orderId == null || orderId.isBlank()) {
            throw new OrderEventRejectedException("orderId 不能为空");
        }
        if (sequence < 1) {
            throw new OrderEventRejectedException("sequence 必须从 1 开始，当前 " + sequence);
        }
        if (type == null) {
            throw new OrderEventRejectedException("type 不能为空");
        }
        if (occurredAtEpochMilli <= 0) {
            throw new OrderEventRejectedException("occurredAtEpochMilli 必须为正数");
        }
    }

    /**
     * 用当前时间构造事件。
     */
    public static OrderEvent of(String orderId, int sequence, OrderEventType type, BigDecimal amount) {
        return new OrderEvent(orderId, sequence, type, amount, System.currentTimeMillis());
    }
}