package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.PricingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;

/**
 * VIP 折扣分支。
 */
@LiteflowComponent(id = "vipDiscount", name = "VIP 折扣")
public class VipDiscountComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(VipDiscountComponent.class);

    private final PricingService pricingService;

    public VipDiscountComponent(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        BigDecimal discount = pricingService.vipDiscount(context.getOriginalAmount());
        context.applyDiscount(discount);
        context.markExecuted("vipDiscount");
        log.info("VIP 折扣 orderNo={} discount={}", context.getOrderNo(), discount);
    }
}
