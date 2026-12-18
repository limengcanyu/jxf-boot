package org.asura.shardingsphere.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderItemTest {

    @Test
    void createLeavesIdNull() {
        OrderItem item = OrderItem.create(1L, 2L, "键盘", 2);

        assertThat(item.id()).isNull();
        assertThat(item.quantity()).isEqualTo(2);
    }

    @Test
    void rejectsNonPositiveOrderId() {
        assertThatThrownBy(() -> OrderItem.create(0L, 2L, "键盘", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 ID");
        assertThatThrownBy(() -> OrderItem.create(null, 2L, "键盘", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 ID");
    }

    @Test
    void rejectsNonPositiveUserId() {
        assertThatThrownBy(() -> OrderItem.create(1L, 0L, "键盘", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
    }

    @Test
    void rejectsNullUserId() {
        assertThatThrownBy(() -> OrderItem.create(1L, null, "键盘", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
    }

    @Test
    void rejectsNullProductName() {
        assertThatThrownBy(() -> OrderItem.create(1L, 2L, null, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("商品名");
    }

    @Test
    void rejectsBlankProductName() {
        assertThatThrownBy(() -> OrderItem.create(1L, 2L, " ", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("商品名");
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> OrderItem.create(1L, 2L, "键盘", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("数量");
    }

    @Test
    void withIdOnlyReplacesIdentifier() {
        OrderItem item = OrderItem.create(1L, 2L, "键盘", 3).withId(11L);

        assertThat(item.id()).isEqualTo(11L);
        assertThat(item.productName()).isEqualTo("键盘");
    }
}
