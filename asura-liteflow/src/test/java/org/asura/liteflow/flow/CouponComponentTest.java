package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.InvalidOrderException;
import org.asura.liteflow.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class CouponComponentTest {

    private CouponComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new CouponComponent(new PricingService()));
    }

    private OrderContext contextWith(String couponCode) {
        OrderContext context = new OrderContext("SO-2", "SKU-1", 3, false, couponCode);
        context.setOriginalAmount(new java.math.BigDecimal("300.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);
        return context;
    }

    @Test
    @DisplayName("满 300 减 50：应付从 300 降到 250")
    void couponAppliesDiscount() {
        OrderContext context = contextWith("SAVE50");

        component.process();

        assertThat(context.getDiscountAmount()).isEqualByComparingTo("50.00");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("250.00");
        assertThat(context.getExecutedNodes()).containsExactly("coupon");
    }

    @Test
    @DisplayName("没到门槛减免为 0，不算错误——用户用了券但没凑够，不该报错")
    void belowThresholdIsZeroNotError() {
        OrderContext context = contextWith("SAVE50");
        context.setOriginalAmount(new java.math.BigDecimal("299.99"));

        component.process();

        assertThat(context.getDiscountAmount()).isEqualByComparingTo("0");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("299.99");
    }

    @Test
    @DisplayName("没传券也走这个分支，减免 0")
    void noCouponIsZero() {
        OrderContext context = contextWith(null);

        component.process();

        assertThat(context.getDiscountAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("不认识的券码是 400，不能静悄悄减 0")
    void unknownCouponIsBadRequest() {
        contextWith("FREE");

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("FREE");
    }
}
