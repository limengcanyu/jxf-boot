package org.asura.shardingsphere.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.web.dto.CreateOrderRequest;
import org.asura.shardingsphere.web.dto.OrderResponse;
import org.asura.shardingsphere.web.dto.PageResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单接口。同一个 URL 在五个规格下行为不同：分表、分库、分库分表、读写分离、不加密。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> place(@Valid @RequestBody CreateOrderRequest request) {
        Order order = orderService.place(request.toCommand());
        return ResponseEntity.created(URI.create("/api/orders/" + order.id()))
                .body(OrderResponse.from(order));
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable Long id) {
        return OrderResponse.from(orderService.require(id));
    }

    @GetMapping
    public List<OrderResponse> listByUser(@RequestParam Long userId) {
        return orderService.listByUser(userId).stream().map(OrderResponse::from).toList();
    }

    @GetMapping("/page")
    public PageResponse<OrderResponse> page(@RequestParam(defaultValue = "1") long current,
                                            @RequestParam(defaultValue = "10") long size) {
        PageResult<Order> page = orderService.page(current, size);
        return new PageResponse<>(page.records().stream().map(OrderResponse::from).toList(),
                page.total(), page.current(), page.size(), page.pages());
    }

    @GetMapping("/count")
    public long count() {
        return orderService.count();
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@PathVariable Long id) {
        return OrderResponse.from(orderService.cancel(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        orderService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
