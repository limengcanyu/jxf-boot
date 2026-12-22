package org.asura.statemachine.exception;

import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * 当前状态下不允许该事件。响应里带上"当前能做什么"，客户端不用猜，前端也不必再抄一份状态表。
 */
public class IllegalTransitionException extends OrderException {

    private final OrderStatus status;
    private final OrderEvent event;
    private final List<OrderEvent> allowedEvents;

    public IllegalTransitionException(OrderStatus status, OrderEvent event, List<OrderEvent> allowedEvents) {
        super(HttpStatus.CONFLICT, "订单当前状态 " + status + " 不允许执行 " + event);
        this.status = status;
        this.event = event;
        this.allowedEvents = List.copyOf(allowedEvents);
    }

    public OrderStatus getCurrentStatus() {
        return status;
    }

    public OrderEvent getEvent() {
        return event;
    }

    public List<OrderEvent> getAllowedEvents() {
        return allowedEvents;
    }

    @Override
    public String getTitle() {
        return "状态流转不被允许";
    }
}