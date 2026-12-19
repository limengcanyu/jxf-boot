package org.asura.pulsar.web.dto;

import java.math.BigDecimal;
import java.util.List;
import org.asura.pulsar.domain.BilledOrder;
import org.asura.pulsar.domain.OrderEvent;

/**
 * 单个订单的完整视图：记账状态（billing 订阅算出来的）+ 审计轨迹（audit 订阅收到的原始事件）。
 *
 * <p>两个订阅的数据放在同一个响应里，正好能直观看出"同一批消息被两方各消费了一遍"。</p>
 */
public record OrderViewResponse(
        String orderId,
        String status,
        BigDecimal totalAmount,
        List<OrderEventView> events) {

    public static OrderViewResponse of(BilledOrder billed, List<OrderEvent> events) {
        return new OrderViewResponse(
                billed.orderId(),
                billed.status().name(),
                billed.totalAmount(),
                events.stream().map(OrderEventView::from).toList());
    }
}