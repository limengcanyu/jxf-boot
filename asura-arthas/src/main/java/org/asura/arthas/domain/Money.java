package org.asura.arthas.domain;

import java.math.BigDecimal;

/**
 * 金额，以"分"为最小单位。
 *
 * <p>不用 {@code double}：0.1 + 0.2 的问题在折扣计算里会被放大成"对不上账"。
 * 也不用 {@code BigDecimal} 贯穿全场：内部只需要加减和按百分比打折，long 足够且没有精度陷阱，
 * 只在展示时用 {@link #toYuan()} 转一次。
 */
public record Money(long cents) {

    public static final Money ZERO = new Money(0);

    public Money {
        if (cents < 0) {
            throw new IllegalArgumentException("金额不能为负：" + cents);
        }
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(cents, other.cents));
    }

    public Money times(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("数量不能为负：" + quantity);
        }
        return new Money(Math.multiplyExact(cents, quantity));
    }

    /**
     * 打掉 {@code percent} 个点，向上取整到分，避免"折后价少收消费者一分钱"。
     *
     * <p>用 {@code multiplyExact}/{@code addExact} 而不是裸乘：金额过大时裸乘会静默回绕成一个
     * 看起来正常的正数，报出去的价就是错的；溢出直接抛 {@code ArithmeticException}，宁可 500 也不出错价。
     */
    public Money percentOff(int percent) {
        if (percent < 0 || percent > 100) {
            throw new IllegalArgumentException("折扣必须在 0~100 之间：" + percent);
        }
        long discounted = Math.multiplyExact(cents, 100L - percent);
        return new Money(Math.addExact(discounted, 99) / 100);
    }

    public String toYuan() {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }
}
