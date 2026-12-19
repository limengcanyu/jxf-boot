package org.asura.statemachine.domain;

import java.util.Optional;
import java.util.stream.Stream;

/**
 * 订单事件。枚举名即对外协议里的事件代码，不再额外维护一个 code 字段（少一份能对不上的数据）。
 * REVERT 之类没有转移使用的常量不要留在这里。
 */
public enum OrderEvent {

    PAY("支付"),
    SHIP("发货"),
    DELIVER("送达"),
    COMPLETE("确认收货"),
    CANCEL("取消"),
    REFUND("退款");

    private final String description;

    OrderEvent(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }

    public static Optional<OrderEvent> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String normalized = value.trim();
        return Stream.of(values())
                .filter(event -> event.name().equalsIgnoreCase(normalized))
                .findFirst();
    }
}