package org.asura.liteflow.service;

import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.exception.InvalidOrderException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 计价规则是纯函数，不需要起 Spring、不需要跑链路。
 */
class PricingServiceTest {

    private final PricingService pricingService = new PricingService();
    private final StockItem keyboard = new StockItem("SKU-1", "机械键盘", new BigDecimal("100.00"), 10);

    @Test
    @DisplayName("原价 = 单价 × 数量，保留两位小数")
    void originalPrice() {
        assertThat(pricingService.originalPrice(keyboard, 3)).isEqualByComparingTo("300.00");
        assertThat(pricingService.originalPrice(keyboard, 1).scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("VIP 固定九折，即减免 10%")
    void vipDiscount() {
        assertThat(pricingService.vipDiscount(new BigDecimal("200.00"))).isEqualByComparingTo("20.00");
        assertThat(pricingService.vipDiscount(new BigDecimal("99.99"))).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("优惠券达到门槛才减免，满 300 减 50")
    void couponNeedsThreshold() {
        assertThat(pricingService.couponDiscount(new BigDecimal("300.00"), "SAVE50"))
                .isEqualByComparingTo("50.00");
        assertThat(pricingService.couponDiscount(new BigDecimal("299.99"), "SAVE50"))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("没传券不减钱，传了不认识的券是参数错误")
    void unknownCouponIsBadRequest() {
        assertThat(pricingService.couponDiscount(new BigDecimal("500.00"), null))
                .isEqualByComparingTo("0");
        // 空白券码与 null 同义：前端清空输入框后会传空串
        assertThat(pricingService.couponDiscount(new BigDecimal("500.00"), "   "))
                .isEqualByComparingTo("0");
        assertThatThrownBy(() -> pricingService.couponDiscount(new BigDecimal("500.00"), "FREE"))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("FREE");
    }
}