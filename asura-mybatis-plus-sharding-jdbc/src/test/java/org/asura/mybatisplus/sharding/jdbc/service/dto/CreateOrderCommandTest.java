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