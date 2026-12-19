package org.asura.mongodb.converter;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 金额双向转换器。
 *
 * <p>这两个类各只有一行，但它们决定了"钱存进去还能不能原样取出来"。
 * 断言的重点不是"能转"，而是<b>精度与标度不变</b>：Mongo 里 Decimal128 保留标度，
 * 一旦中间经过 double，{@code 0.10} 就会变成 {@code 0.1000000000000000055511151231257827}。</p>
 */
class Decimal128ConverterTest {

    private final BigDecimalToDecimal128Converter toDecimal = new BigDecimalToDecimal128Converter();
    private final Decimal128ToBigDecimalConverter toBigDecimal = new Decimal128ToBigDecimalConverter();

    @Test
    @DisplayName("写入：值相等且标度保留（599.00 不能变成 599 或 599.0）")
    void writingKeepsValueAndScale() {
        Decimal128 stored = toDecimal.convert(new BigDecimal("599.00"));

        assertThat(stored.bigDecimalValue()).isEqualByComparingTo("599.00");
        assertThat(stored.bigDecimalValue().scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("往返：超出 double 有效位的金额不丢精度")
    void roundTripKeepsPrecisionBeyondDouble() {
        BigDecimal amount = new BigDecimal("12345678901234567890.123456");

        BigDecimal restored = toBigDecimal.convert(toDecimal.convert(amount));

        assertThat(restored).isEqualByComparingTo(amount);
        assertThat(restored.toPlainString()).isEqualTo("12345678901234567890.123456");
    }

    @Test
    @DisplayName("往返：负数、零、极小值都能原样回来")
    void roundTripHandlesEdgeValues() {
        assertThat(toBigDecimal.convert(toDecimal.convert(new BigDecimal("-0.01"))))
                .isEqualByComparingTo("-0.01");
        assertThat(toBigDecimal.convert(toDecimal.convert(BigDecimal.ZERO)))
                .isEqualByComparingTo("0");
        assertThat(toBigDecimal.convert(toDecimal.convert(new BigDecimal("0.000000000000000001"))))
                .isEqualByComparingTo("0.000000000000000001");
    }

    @Test
    @DisplayName("读取：直接给出的 Decimal128 也能转成 BigDecimal")
    void readingConvertsDecimal128() {
        assertThat(toBigDecimal.convert(Decimal128.parse("1299.99"))).isEqualByComparingTo("1299.99");
    }
}