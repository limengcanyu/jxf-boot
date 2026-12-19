package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.service.PricingService;
import org.asura.liteflow.service.StockService;

import java.math.BigDecimal;

/**
 * 计价节点：算原价，并把应付金额初始化成原价（后续折扣节点在此基础上减）。
 */
@LiteflowComponent(id = "price", name = "计算原价")
public class PriceComponent extends NodeComponent {

    private final PricingService pricingService;
    private final StockService stockService;

    public PriceComponent(PricingService pricingService, StockService stockService) {
        this.pricingService = pricingService;
        this.stockService = stockService;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        StockItem item = stockService.requireStock(context.getSkuId());
        BigDecimal original = pricingService.originalPrice(item, context.getQuantity());
        context.setOriginalAmount(original);
        context.markExecuted("price");
    }
}