package org.asura.liteflow.service;

import org.asura.liteflow.domain.Coupon;
import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.service.exception.InvalidOrderException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 计价规则。纯计算，不认识状态机也不认识 LiteFlow，可以直接单元测试。
 * <p>
 * 这是本模块的核心主张：<b>组件只做"取上下文 → 调服务 → 回写"，规则留在服务里</b>。
 * 规则一旦写进 {@code NodeComponent}，就只能起 Spring 才能测，改一次要跑一遍整条链。
 */
@Service
public class PricingService {

    private static final BigDecimal VIP_DISCOUNT_RATE = new BigDecimal("0.10");

    public BigDecimal originalPrice(StockItem item, int quantity) {
        return item.unitPrice().multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * VIP 一律九折（减免 10%），与优惠券不叠加——业务上二选一，链上由 IF 分支决定走哪个。
     */
    public BigDecimal vipDiscount(BigDecimal originalAmount) {
        return originalAmount.multiply(VIP_DISCOUNT_RATE).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 优惠券：未满足门槛返回 0（不是报错——用户用了不满足条件的券，通常只是不生效）。
     */
    public BigDecimal couponDiscount(BigDecimal originalAmount, String couponCode) {
        if (couponCode == null || couponCode.isBlank()) {
            return BigDecimal.ZERO;
        }
        Coupon coupon = Coupon.parse(couponCode)
                .orElseThrow(() -> new InvalidOrderException("未知优惠券：" + couponCode));
        if (originalAmount.compareTo(coupon.getThreshold()) < 0) {
            return BigDecimal.ZERO;
        }
        return coupon.getOff().min(originalAmount).setScale(2, RoundingMode.HALF_UP);
    }
}