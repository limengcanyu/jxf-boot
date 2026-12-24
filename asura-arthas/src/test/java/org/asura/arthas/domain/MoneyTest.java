package org.asura.arthas.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 金额的算术契约。重点在 {@code percentOff} 的取整方向：向上取整到分，
 * 折扣不能让商家少收钱，也不能让总价出现半分。
 */
class MoneyTest {

    @Test
    void addsAndMultipliesWithoutPrecisionLoss() {
        assertThat(new Money(1999).plus(new Money(1)).cents()).isEqualTo(2000);
        assertThat(new Money(1999).times(3).cents()).isEqualTo(5997);
        assertThat(new Money(1999).toYuan()).isEqualTo("19.99");
    }

    @Test
    @DisplayName("数量 0 合法、结果是 0：`< 0` 写成 `<= 0` 会让「空购物车」直接抛异常")
    void zeroQuantityIsAllowedAndYieldsZero() {
        assertThat(new Money(1999).times(0).cents()).isZero();
    }

    @Test
    void rejectsNegativeAmountAndQuantity() {
        assertThatThrownBy(() -> new Money(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为负");
        assertThatThrownBy(() -> new Money(100).times(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("数量");
    }

    @Test
    void roundsPercentOffUpToTheCent() {
        // 6997 * 85% = 5947.45 分 → 5948
        assertThat(new Money(6997).percentOff(15).cents()).isEqualTo(5948);
        // 整分不多收：1000 * 90% = 900
        assertThat(new Money(1000).percentOff(10).cents()).isEqualTo(900);
        assertThat(new Money(1000).percentOff(0).cents()).isEqualTo(1000);
        assertThat(new Money(1000).percentOff(100).cents()).isZero();
    }

    @Test
    void rejectsOverflowInsteadOfReturningAWrongPrice() {
        // Long.MAX_VALUE / 100 就已经到边界：再乘 100 会回绕，裸乘会算出一个"看着正常"的错价
        long tooLarge = Long.MAX_VALUE / 100 + 1;

        assertThatThrownBy(() -> new Money(tooLarge).percentOff(0))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new Money(Long.MAX_VALUE).plus(new Money(1)))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new Money(Long.MAX_VALUE).times(2))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void rejectsOutOfRangePercent() {
        assertThatThrownBy(() -> new Money(100).percentOff(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Money(100).percentOff(101))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
