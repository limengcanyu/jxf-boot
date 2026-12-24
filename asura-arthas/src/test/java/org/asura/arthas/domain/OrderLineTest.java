package org.asura.arthas.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 行级校验。数量必须在构造时就挡住——放到计价里判断，会出现"数量 0 的行算 0 元然后被当成正常订单"。
 */
class OrderLineTest {

    @Test
    void computesLineAmount() {
        OrderLine line = new OrderLine("A-1", new Money(1999), 3);

        assertThat(line.amount().cents()).isEqualTo(5997);
    }

    @Test
    void rejectsBlankSku() {
        assertThatThrownBy(() -> new OrderLine(" ", new Money(100), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sku");
        assertThatThrownBy(() -> new OrderLine(null, new Money(100), 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("数量 1 是合法下界：`< 1` 写成 `<= 1` 会让「只买一件」整单失败")
    void acceptsSingleQuantity() {
        OrderLine line = new OrderLine("A-1", new Money(1999), 1);

        assertThat(line.amount().cents()).isEqualTo(1999);
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> new OrderLine("A-1", new Money(100), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("数量");
    }

    @Test
    void rejectsNullPrice() {
        assertThatThrownBy(() -> new OrderLine("A-1", null, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unitPrice");
    }
}
