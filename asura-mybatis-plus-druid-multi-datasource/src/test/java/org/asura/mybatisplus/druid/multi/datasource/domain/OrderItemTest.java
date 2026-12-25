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

    /**
     * 三个上/下界：商品名恰好 128 字符、单价 0.00（不是负数）、单价恰好 10 位整数。
     * 这几个是"等于上限还不该拒、等于下限还不该拒"的端点，边界变异只能靠它们杀。
     */
    @Test
    void acceptsTheColumnAndRangeBoundaries() {
        assertThat(new OrderItem("名".repeat(128), 1, new BigDecimal("1.00")).productName()).hasSize(128);
        assertThat(new OrderItem("赠品", 1, new BigDecimal("0.00")).price()).isEqualByComparingTo("0.00");
        assertThat(new OrderItem("键盘", 1, new BigDecimal("9999999999.99")).price())
                .isEqualByComparingTo("9999999999.99");
    }
}
