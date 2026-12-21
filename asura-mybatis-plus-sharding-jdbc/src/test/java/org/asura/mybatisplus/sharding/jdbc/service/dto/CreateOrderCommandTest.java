package org.asura.mybatisplus.sharding.jdbc.service.dto;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreateOrderCommandTest {

    @Test
    void keepsValidValues() {
        CreateOrderCommand command = new CreateOrderCommand("SO-1", 2L, new BigDecimal("1.00"));

        assertThat(command.orderNo()).isEqualTo("SO-1");
        assertThat(command.userId()).isEqualTo(2L);
    }

    @Test
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> new CreateOrderCommand("   ", 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
        assertThatThrownBy(() -> new CreateOrderCommand(null, 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
    }

    @Test
    void rejectsNonPositiveUserId() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 0L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
    }

    /**
     * 与 {@code amount DECIMAL(12,2)} 对齐：超过 10 位整数 + 2 位小数就必须在入参层拦下。
     * 不拦的话会一路走到 MySQL 报 {@code Out of range value for column 'amount'}，对外是 500。
     */
    @Test
    void rejectsAmountBeyondTheDecimalColumn() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, new BigDecimal("10000000000.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("超出范围");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, new BigDecimal("999999999999.99")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10 位整数");
    }

    /** 边界正好落在上限下面一位：必须放行，否则正常大额订单被误伤。 */
    @Test
    void acceptsAmountJustBelowTheLimit() {
        assertThat(new CreateOrderCommand("SO-1", 1L, new BigDecimal("9999999999.99")).amount())
                .isEqualByComparingTo("9999999999.99");
    }

    @Test
    void rejectsNonPositiveAmount() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
    }
}