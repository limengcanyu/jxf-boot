package org.asura.pulsar.web.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import org.asura.pulsar.domain.OrderEventType;

/**
 * 发布一个订单事件。
 *
 * @param orderId  订单号，同时作为消息 key
 * @param sequence 同一订单内的事件序号，从 1 开始
 * @param type     事件类型
 * @param amount   金额，{@code SHIPPED} 可以不给
 */
public record PlaceOrderRequest(
        @NotBlank String orderId,
        @Min(1) int sequence,
        @NotNull OrderEventType type,
        BigDecimal amount) {
}