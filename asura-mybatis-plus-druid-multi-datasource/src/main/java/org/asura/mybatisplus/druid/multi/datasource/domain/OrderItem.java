package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 订单行，和订单同库（订单库），可以放在同一个本地事务里。
 */
public record OrderItem(String productName, int quantity, BigDecimal price) {

    public OrderItem {
        if (productName == null || productName.isBlank()) {
            throw new IllegalArgumentException("productName 不能为空");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity 必须大于 0");
        }
        if (price == null || price.signum() < 0) {
            throw new IllegalArgumentException("price 不能为负数");
        }
        price = price.setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal subtotal() {
        return price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }
}
