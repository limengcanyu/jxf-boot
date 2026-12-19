package org.asura.sse.web;

import org.asura.sse.service.OrderEventService;
import org.asura.sse.web.dto.OrderStatusPublishedView;
import org.asura.sse.web.dto.OrderView;
import org.asura.sse.web.dto.UpdateOrderStatusRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 订单入口。改一次状态就推一条事件，是"业务写操作 → 实时通知"的最小闭环。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderEventService orderEventService;

    public OrderController(OrderEventService orderEventService) {
        this.orderEventService = orderEventService;
    }

    @GetMapping
    public List<OrderView> list() {
        return orderEventService.findAll().stream().map(OrderView::from).toList();
    }

    @GetMapping("/{orderNo}")
    public OrderView detail(@PathVariable String orderNo) {
        return OrderView.from(orderEventService.find(orderNo));
    }

    /**
     * 改状态并推送。返回 200 + 事件 id 与送达数，调用方能立刻知道"有没有人收到"。
     */
    @PostMapping("/{orderNo}/status")
    public OrderStatusPublishedView updateStatus(@PathVariable String orderNo,
                                                 @Valid @RequestBody UpdateOrderStatusRequest request) {
        OrderEventService.PublishResult result =
                orderEventService.updateStatus(orderNo, request.status(), request.remark());
        return new OrderStatusPublishedView(
                result.event().orderNo(), result.event().status(), result.eventId(), result.delivered());
    }
}