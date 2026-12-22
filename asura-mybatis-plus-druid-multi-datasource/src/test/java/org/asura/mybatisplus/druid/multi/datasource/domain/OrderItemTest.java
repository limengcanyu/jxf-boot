package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderItemTest {

    @Test
    void subtotalMultipliesQuantityAndKeepsTwoDecimals() {
        OrderItem item = new OrderItem("机械键盘", 3, new BigDecimal("199.9"));

        assertThat(item.subtotal()).isEqualByComparingTo("599.70");
    }

    @Test
    void priceIsNormalizedToTwoDecimals() {
        OrderItem item = new OrderItem("鼠标垫", 1, new BigDecimal("30.005"));

        assertThat(item.price()).isEqualByComparingTo("30.01");
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> new OrderItem("键盘", 0, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quantity");
    }

    @Test
    void rejectsNegativePrice() {
        assertThatThrownBy(() -> new OrderItem("键盘", 1, new BigDecimal("-1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("price");
    }

    @Test
    void rejectsBlankProductName() {
        assertThatThrownBy(() -> new OrderItem(" ", 1, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("productName");
    }

    @Test
    void rejectsNullProductNameAndNullPrice() {
        assertThatThrownBy(() -> new OrderItem(null, 1, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("productName");

        // null 与“负数”是两条分支：只判 signum 会在 null 上 NPE
        assertThatThrownBy(() -> new OrderItem("键盘", 1, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("price");
    }
    @Test
    void rejectsProductNameLongerThanColumn() {
        assertThatThrownBy(() -> new OrderItem("名".repeat(129), 1, new BigDecimal("1.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("128");
    }

    @Test
    void rejectsPriceWiderThanDecimal() {
        assertThatThrownBy(() -> new OrderItem("键盘", 1, new BigDecimal("99999999999.99")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DECIMAL(12,2)");
    }

}
