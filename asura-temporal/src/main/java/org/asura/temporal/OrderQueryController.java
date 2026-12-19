package org.asura.temporal;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** 按订单号查询落库记录。 */
@RestController
@RequestMapping("/orders")
public class OrderQueryController {

    private final OrderService orderService;

    public OrderQueryController(OrderService orderService) {
        this.orderService = orderService;
    }

    /**
     * 查不到返回 404，而不是 200 + 空 body：前端把"空 body"当成功解析，会把不存在的订单显示成
     * "状态为空"的订单，排查时得先去翻日志。
     */
    @GetMapping("/{orderId}")
    public ResponseEntity<OrderInfo> getOrder(@PathVariable String orderId) {
        OrderInfo info = orderService.getByOrderId(orderId);
        return info == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(info);
    }
}
