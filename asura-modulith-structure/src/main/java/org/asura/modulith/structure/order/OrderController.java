package org.asura.modulith.structure.order;

import java.net.URI;

import jakarta.validation.Valid;
import org.asura.modulith.structure.order.dto.OrderView;
import org.asura.modulith.structure.order.dto.PlaceOrderRequest;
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

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    /**
     * 返回 202 而不是 201：此刻订单只是 PENDING，库存结果稍后才通过事件回来。
     * 回 201 会让调用方以为"已经下单成功"，其实可能马上被拒。
     */
    @PostMapping
    public ResponseEntity<OrderView> place(@Valid @RequestBody PlaceOrderRequest request) {
        OrderView view = orderService.place(request);
        // 202 同样给 Location：订单稍后可能被拒，调用方要按这个地址回来查结果，
        // 而不是自己拼 /api/orders/{id}
        return ResponseEntity.accepted()
                .location(URI.create("/api/orders/" + view.orderId()))
                .body(view);
    }

    @GetMapping("/{id}")
    public OrderView get(@PathVariable long id) {
        return orderService.require(id);
    }
}
