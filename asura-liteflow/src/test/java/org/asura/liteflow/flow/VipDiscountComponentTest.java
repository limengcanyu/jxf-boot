package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class VipDiscountComponentTest {

    private VipDiscountComponent component;

    @BeforeEach
    void setUp() {
        component = spy(new VipDiscountComponent(new PricingService()));
    }

    @Test
    @DisplayName("VIP 九折：原价 200 减 20")
    void appliesTenPercentOff() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 2, true, null);
        context.setOriginalAmount(new BigDecimal("200.00"));
        doReturn(context).when(component).getContextBean(OrderContext.class);

        component.process();

        assertThat(context.getDiscountAmount()).isEqualByComparingTo("20.00");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("180.00");
        assertThat(context.getExecutedNodes()).containsExactly("vipDiscount");
    }
}
