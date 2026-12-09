package org.asura.pulsar.web.dto;

import java.math.BigDecimal;
import org.asura.pulsar.domain.OrderEvent;

/**
 * 对外暴露的事件视图。不让 domain 的 {@link OrderEvent} 直接当响应体，
 * 是为了以后给消息体加字段时不会顺手把内部字段暴露到 API 上。
 */
public record OrderEventView(String orderId, int sequence, String type, BigDecimal amount, long occurredAtEpochMilli) {

    public static OrderEventView from(OrderEvent event) {
        return new OrderEventView(
                event.orderId(),
                event.sequence(),
                event.type().name(),
                event.amount(),
                event.occurredAtEpochMilli());
    }
}