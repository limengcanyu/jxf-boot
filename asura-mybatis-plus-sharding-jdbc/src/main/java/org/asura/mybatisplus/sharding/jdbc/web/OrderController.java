package org.asura.mybatisplus.sharding.jdbc.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.service.OrderService;
import org.asura.mybatisplus.sharding.jdbc.service.ShardInspectionService;
import org.asura.mybatisplus.sharding.jdbc.web.dto.CreateOrderRequest;
import org.asura.mybatisplus.sharding.jdbc.web.dto.OrderResponse;
import org.asura.mybatisplus.sharding.jdbc.web.dto.PageResponse;
import org.asura.mybatisplus.sharding.jdbc.web.dto.ShardDistributionResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    private final ShardInspectionService shardInspectionService;

    public OrderController(OrderService orderService, ShardInspectionService shardInspectionService) {
        this.orderService = orderService;
        this.shardInspectionService = shardInspectionService;
    }

    /**
     * 有分片键的查询：userId 决定库，只发一条 SQL 到一个库。
     */
    @GetMapping
    public List<OrderResponse> list(@RequestParam Long userId) {
        return orderService.listByUser(userId).stream().map(OrderResponse::from).toList();
    }

    /**
     * 无分片键的分页查询：广播到 2 库 × 2 表，再由分片层归并、重写 limit。
     */
    @GetMapping("/page")
    public PageResponse<OrderResponse> page(@RequestParam(defaultValue = "1") long current,
                                            @RequestParam(defaultValue = "10") long size) {
        return PageResponse.from(orderService.page(current, size), OrderResponse::from);
    }

    /**
     * 分片落点：直连 4 个物理表数行数，用来验证数据真的分散到了不同库表。
     */
    @GetMapping("/shards")
    public ShardDistributionResponse shards() {
        return ShardDistributionResponse.from(shardInspectionService.distribution());
    }

    @GetMapping("/count")
    public long count() {
        return orderService.count();
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable Long id) {
        return OrderResponse.from(orderService.require(id));
    }

    @PostMapping
    public ResponseEntity<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request) {
        Order order = orderService.place(request.toCommand());
        return ResponseEntity.created(URI.create("/api/orders/" + order.id()))
                .body(OrderResponse.from(order));
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@PathVariable Long id) {
        return OrderResponse.from(orderService.cancel(id));
    }
}
