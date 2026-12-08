package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.PricingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;

/**
 * 优惠券分支。未传券或未达门槛时减免为 0，不算错误。
 */
@LiteflowComponent(id = "coupon", name = "优惠券")
public class CouponComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(CouponComponent.class);

    private final PricingService pricingService;

    public CouponComponent(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        BigDecimal discount = pricingService.couponDiscount(
                context.getOriginalAmount(), context.getCouponCode());
        context.applyDiscount(discount);
        context.markExecuted("coupon");
        log.info("优惠券结算 orderNo={} code={} discount={}",
                context.getOrderNo(), context.getCouponCode(), discount);
    }
}
