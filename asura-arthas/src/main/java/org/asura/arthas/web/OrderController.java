package org.asura.arthas.web;

import java.util.List;

import org.asura.arthas.domain.Money;
import org.asura.arthas.domain.OrderLine;
import org.asura.arthas.service.PricingService;
import org.asura.arthas.web.dto.QuoteLineRequest;
import org.asura.arthas.web.dto.QuoteRequest;
import org.asura.arthas.web.dto.QuoteResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * 报价入口。请求体用 {@code @Valid} 触发校验，校验失败由 {@code ApiExceptionHandler} 翻成 400。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final PricingService pricingService;

    public OrderController(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @PostMapping("/quote")
    public QuoteResponse quote(@RequestBody @Valid QuoteRequest request) {
        List<OrderLine> lines = request.lines().stream()
                .map(OrderController::toOrderLine)
                .toList();
        return QuoteResponse.from(pricingService.quote(lines));
    }

    private static OrderLine toOrderLine(QuoteLineRequest line) {
        return new OrderLine(line.sku(), new Money(line.unitPriceCents()), line.quantity());
    }
}
