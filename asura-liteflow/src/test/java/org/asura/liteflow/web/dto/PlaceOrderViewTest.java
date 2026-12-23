package org.asura.liteflow.web.dto;

import org.asura.liteflow.domain.PlaceOrderResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceOrderViewTest {

    @Test
    @DisplayName("十个字段逐一映射，别把 payable 和 original 接反")
    void mapsEveryField() {
        PlaceOrderResult result = new PlaceOrderResult("SO-1", "SKU-1", "机械键盘", 2,
                new BigDecimal("200.00"), new BigDecimal("20.00"), new BigDecimal("180.00"),
                List.of("validate", "price", "notify", "audit"), List.of("notify"), 12L);

        PlaceOrderView view = PlaceOrderView.from(result);

        assertThat(view.orderNo()).isEqualTo("SO-1");
        assertThat(view.skuId()).isEqualTo("SKU-1");
        assertThat(view.skuName()).isEqualTo("机械键盘");
        assertThat(view.quantity()).isEqualTo(2);
        assertThat(view.originalAmount()).isEqualByComparingTo("200.00");
        assertThat(view.discountAmount()).isEqualByComparingTo("20.00");
        assertThat(view.payableAmount()).isEqualByComparingTo("180.00");
        assertThat(view.executedNodes()).containsExactly("validate", "price", "notify", "audit");
        assertThat(view.bypassFailures()).containsExactly("notify");
        assertThat(view.costMillis()).isEqualTo(12L);
    }
}
