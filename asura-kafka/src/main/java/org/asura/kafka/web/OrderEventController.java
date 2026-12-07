package org.asura.kafka.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.OrderEventPublisher;
import org.asura.kafka.support.EventTracker;
import org.asura.kafka.web.dto.CreateOrderEventRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下单与状态查询接口。
 *
 * <p>写操作一律 POST：原模块用 GET 触发发送，浏览器预取、爬虫扫一遍就会重复下单。</p>
 */
@RestController
@RequestMapping("/api/order-events")
@RequiredArgsConstructor
public class OrderEventController {

    private final OrderEventPublisher publisher;
    private final EventTracker tracker;

    /** 投递订单事件，返回 202：消息已写入 Kafka，处理是异步的。 */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public OrderEvent publish(@Valid @RequestBody CreateOrderEventRequest request) {
        String orderId = request.orderId() == null || request.orderId().isBlank()
                ? UUID.randomUUID().toString()
                : request.orderId();
        OrderEvent event = new OrderEvent(orderId, request.itemName(), request.quantity(), request.amount());
        publisher.publish(event);
        return event;
    }

    /** 消费端已处理的事件（演示用，真实项目查数据库）。 */
    @GetMapping
    public List<OrderEvent> processed() {
        return tracker.processed();
    }

    /** 进了死信的事件及原因，用来确认"失败的消息没有凭空消失"。 */
    @GetMapping("/dead-letters")
    public List<EventTracker.DeadLetter> deadLetters() {
        return tracker.deadLetters();
    }
}
