package org.asura.statemachine.web.dto;

import org.asura.statemachine.domain.OrderEvent;

/**
 * 可执行事件选项：前端据此渲染按钮，不必自己维护状态-事件对照表。
 */
public record OrderEventView(String event, String description) {

    public static OrderEventView from(OrderEvent event) {
        return new OrderEventView(event.name(), event.getDescription());
    }
}