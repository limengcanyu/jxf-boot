package org.asura.statemachine.web;

import jakarta.validation.Valid;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.service.OrderStateMachineService;
import org.asura.statemachine.service.exception.UnknownEventException;
import org.asura.statemachine.web.dto.CreateOrderRequest;
import org.asura.statemachine.web.dto.OrderEventView;
import org.asura.statemachine.web.dto.OrderView;
import org.asura.statemachine.web.dto.TransitionRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * 订单接口。四个端点覆盖全部场景——不要为每个事件再开一个 /pay /ship 之类的端点，
 * 那样转移表会被抄进 URL 里，加一个状态就要改三处。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderStateMachineService orderService;

    public OrderController(OrderStateMachineService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderView> create(@Valid @RequestBody CreateOrderRequest request,
                                            UriComponentsBuilder uriBuilder) {
        Order created = orderService.create(request.orderNo(), request.createdBy(), request.remark());
        URI location = uriBuilder.path("/api/orders/{orderId}").buildAndExpand(created.orderId()).toUri();
        return ResponseEntity.created(location).body(OrderView.from(created));
    }

    @GetMapping
    public List<OrderView> list() {
        return orderService.findAll().stream().map(OrderView::from).toList();
    }

    @GetMapping("/{orderId}")
    public OrderView get(@PathVariable String orderId) {
        return OrderView.from(orderService.get(orderId));
    }

    /**
     * 当前可执行的事件，供前端决定展示哪些操作按钮。
     */
    @GetMapping("/{orderId}/events")
    public List<OrderEventView> allowedEvents(@PathVariable String orderId) {
        return orderService.allowedEvents(orderId).stream().map(OrderEventView::from).toList();
    }

    @PostMapping("/{orderId}/events")
    public OrderView sendEvent(@PathVariable String orderId, @Valid @RequestBody TransitionRequest request) {
        OrderEvent event = OrderEvent.parse(request.event())
                .orElseThrow(() -> new UnknownEventException(request.event()));
        return OrderView.from(orderService.sendEvent(orderId, event));
    }
}