package org.asura.ddd.structure.order.web;

import jakarta.validation.Valid;
import org.asura.ddd.structure.order.application.OrderService;
import org.asura.ddd.structure.order.application.dto.OrderLineCommand;
import org.asura.ddd.structure.order.application.dto.PlaceOrderCommand;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.order.web.dto.OrderResponse;
import org.asura.ddd.structure.order.web.dto.PlaceOrderRequest;
import org.asura.ddd.structure.shared.model.PageResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单接口。
 * <p>
 * 状态迁移拆成独立端点而不是一个 {@code PUT /status}：每个端点对应一个明确的业务动作，
 * 权限、审计、限流都可以按端点分别配置，也不会出现"客户端传了个 PENDING 想跳级"的情况。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse place(@Valid @RequestBody PlaceOrderRequest request) {
        PlaceOrderCommand command = new PlaceOrderCommand(
                request.userId(),
                new ShippingAddress(request.shippingAddress().province(), request.shippingAddress().city(),
                        request.shippingAddress().district(), request.shippingAddress().detail(),
                        request.shippingAddress().zipCode()),
                request.items().stream()
                        .map(item -> new OrderLineCommand(item.productId(), item.quantity()))
                        .toList());
        return OrderResponse.from(orderService.place(command));
    }

    @GetMapping("/{orderId}")
    public OrderResponse get(@PathVariable String orderId) {
        return OrderResponse.from(orderService.require(orderId));
    }

    @GetMapping
    public PageResult<OrderResponse> search(@RequestParam(required = false) String userId,
                                            @RequestParam(required = false) OrderStatus status,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return orderService.search(userId, status, page, size).map(OrderResponse::from);
    }

    @PostMapping("/{orderId}/confirm")
    public OrderResponse confirm(@PathVariable String orderId) {
        return OrderResponse.from(orderService.confirm(orderId));
    }

    @PostMapping("/{orderId}/pay")
    public OrderResponse pay(@PathVariable String orderId) {
        return OrderResponse.from(orderService.pay(orderId));
    }

    @PostMapping("/{orderId}/ship")
    public OrderResponse ship(@PathVariable String orderId) {
        return OrderResponse.from(orderService.ship(orderId));
    }

    @PostMapping("/{orderId}/complete")
    public OrderResponse complete(@PathVariable String orderId) {
        return OrderResponse.from(orderService.complete(orderId));
    }

    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancel(@PathVariable String orderId) {
        return OrderResponse.from(orderService.cancel(orderId));
    }
}
