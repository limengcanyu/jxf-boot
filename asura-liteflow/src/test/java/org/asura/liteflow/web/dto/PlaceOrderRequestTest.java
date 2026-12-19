package org.asura.liteflow.web.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceOrderRequestTest {

    @Test
    @DisplayName("vip 传 null 当 false，不能自动拆箱炸 NPE")
    void nullVipIsFalse() {
        assertThat(new PlaceOrderRequest("SKU-1", 1, null, null).vipFlag()).isFalse();
        assertThat(new PlaceOrderRequest("SKU-1", 1, false, null).vipFlag()).isFalse();
        assertThat(new PlaceOrderRequest("SKU-1", 1, true, null).vipFlag()).isTrue();
    }
}
