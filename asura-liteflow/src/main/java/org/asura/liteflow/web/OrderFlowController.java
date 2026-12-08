package org.asura.liteflow.web;

import jakarta.validation.Valid;
import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.service.OrderFlowService;
import org.asura.liteflow.web.dto.PlaceOrderRequest;
import org.asura.liteflow.web.dto.PlaceOrderView;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下单入口。控制器只做协议转换：校验请求 → 调服务 → 转视图，不参与任何流程编排。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderFlowController {

    private final OrderFlowService orderFlowService;

    public OrderFlowController(OrderFlowService orderFlowService) {
        this.orderFlowService = orderFlowService;
    }

    @PostMapping("/place")
    public PlaceOrderView place(@Valid @RequestBody PlaceOrderRequest request) {
        PlaceOrderResult result = orderFlowService.place(
                request.skuId(), request.quantity(), request.vipFlag(), request.couponCode());
        return PlaceOrderView.from(result);
    }
}
