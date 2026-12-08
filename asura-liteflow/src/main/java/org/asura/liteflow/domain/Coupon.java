package org.asura.liteflow.domain;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 优惠券规则。真实项目里来自数据库，这里用一个枚举把"门槛 + 面额"说清楚。
 */
public enum Coupon {

    SAVE50("满300减50", new BigDecimal("300"), new BigDecimal("50"));

    private final String description;
    private final BigDecimal threshold;
    private final BigDecimal off;

    Coupon(String description, BigDecimal threshold, BigDecimal off) {
        this.description = description;
        this.threshold = threshold;
        this.off = off;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getThreshold() {
        return threshold;
    }

    public BigDecimal getOff() {
        return off;
    }

    public static Optional<Coupon> parse(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim();
        return Stream.of(values())
                .filter(coupon -> coupon.name().equalsIgnoreCase(normalized))
                .findFirst();
    }
}