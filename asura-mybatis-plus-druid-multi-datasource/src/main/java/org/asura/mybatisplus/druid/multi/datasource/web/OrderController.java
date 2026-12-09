package org.asura.mybatisplus.druid.multi.datasource.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.service.CompanyService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderPlacementService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderService;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.CompanyResponse;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.CreateOrderRequest;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.OrderDetailResponse;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.OrderResponse;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.UserResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    private final OrderPlacementService orderPlacementService;

    private final UserService userService;

    private final CompanyService companyService;

    public OrderController(OrderService orderService, OrderPlacementService orderPlacementService,
                           UserService userService, CompanyService companyService) {
        this.orderService = orderService;
        this.orderPlacementService = orderPlacementService;
        this.userService = userService;
        this.companyService = companyService;
    }

    @GetMapping
    public List<OrderResponse> list() {
        return orderService.findAll().stream().map(OrderResponse::from).toList();
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable Long id) {
        return OrderResponse.from(orderService.require(id));
    }

    /**
     * 跨库读：订单 + 用户 + 公司三张表分别在三个库，分开查再组装。
     */
    @GetMapping("/{id}/detail")
    public OrderDetailResponse detail(@PathVariable Long id) {
        Order order = orderService.require(id);
        return new OrderDetailResponse(
                OrderResponse.from(order),
                UserResponse.from(userService.require(order.userId())),
                CompanyResponse.from(companyService.require(order.companyId())));
    }

    /**
     * 跨库写：用户库计数 + 订单库下单，两个本地事务 + 失败补偿。
     */
    @PostMapping
    public ResponseEntity<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request) {
        Order order = orderPlacementService.place(request.toCommand());
        return ResponseEntity.created(URI.create("/api/orders/" + order.id()))
                .body(OrderResponse.from(order));
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@PathVariable Long id) {
        return OrderResponse.from(orderService.cancel(id));
    }
}
