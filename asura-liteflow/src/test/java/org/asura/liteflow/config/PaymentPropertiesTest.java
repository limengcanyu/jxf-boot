package org.asura.liteflow.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 单笔限额必须永远有个值：配置里漏了这项，支付网关会因为 null 直接 NPE。
 */
class PaymentPropertiesTest {

    @Test
    @DisplayName("没配 single-limit 时兜底 5000，而不是 null")
    void defaultsTo5000() {
        assertThat(new PaymentProperties(null).singleLimit()).isEqualByComparingTo("5000");
    }

    @Test
    @DisplayName("配了就按配的走")
    void keepsConfiguredValue() {
        assertThat(new PaymentProperties(new BigDecimal("999")).singleLimit()).isEqualByComparingTo("999");
    }
}
