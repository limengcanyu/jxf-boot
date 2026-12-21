package org.asura.shardingsphere.service.dto;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 下单入参的自校验。HTTP 层有 {@code @Valid}，但服务被内部直接调用时没有，
 * 所以入参自己必须挡住"分片键为负"和"金额超列范围"——这两条不挡就是 500。
 */
class CreateOrderCommandTest {

    @Test
    void keepsValidValues() {
        CreateOrderCommand command = new CreateOrderCommand("SO-1", 2L, new BigDecimal("1.00"));

        assertThat(command.orderNo()).isEqualTo("SO-1");
        assertThat(command.userId()).isEqualTo(2L);
    }

    @Test
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> new CreateOrderCommand("  ", 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
        assertThatThrownBy(() -> new CreateOrderCommand(null, 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveUserIdBecauseItIsTheShardKey() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", -1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 0L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveAmount() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** 与 {@code amount DECIMAL(12,2)} 对齐：超了会在 MySQL 报 Out of range，对外 500。 */
    @Test
    void rejectsAmountBeyondTheDecimalColumn() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, new BigDecimal("10000000000.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10 位整数");
    }

    @Test
    void acceptsAmountJustBelowTheLimit() {
        assertThat(new CreateOrderCommand("SO-1", 1L, new BigDecimal("9999999999.99")).amount())
                .isEqualByComparingTo("9999999999.99");
    }
}
