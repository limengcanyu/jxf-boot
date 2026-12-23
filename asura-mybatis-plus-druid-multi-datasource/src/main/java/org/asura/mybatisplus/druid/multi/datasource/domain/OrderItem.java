package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 订单行，和订单同库（订单库），可以放在同一个本地事务里。
 */
public record OrderItem(String productName, int quantity, BigDecimal price) {

    /** {@code t_order_item.product_name} 是 {@code VARCHAR(128)}。 */
    public static final int MAX_PRODUCT_NAME_LENGTH = 128;

    /** {@code t_order_item.price} 是 {@code DECIMAL(12,2)}：整数位最多 10 位。 */
    public static final int MAX_PRICE_INTEGER_DIGITS = 10;

    public OrderItem {
        if (productName == null || productName.isBlank()) {
            throw new IllegalArgumentException("productName 不能为空");
        }
        // 列宽是数据库的约束，领域对象不拦就只能在 INSERT 时变成 500（"服务内部错误"）
        if (productName.length() > MAX_PRODUCT_NAME_LENGTH) {
            throw new IllegalArgumentException("productName 不能超过 " + MAX_PRODUCT_NAME_LENGTH
                    + " 个字符，收到 " + productName.length());
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity 必须大于 0");
        }
        if (price == null || price.signum() < 0) {
            throw new IllegalArgumentException("price 不能为负数");
        }
        price = price.setScale(2, RoundingMode.HALF_UP);
        if (price.precision() - price.scale() > MAX_PRICE_INTEGER_DIGITS) {
            throw new IllegalArgumentException("price 整数位不能超过 " + MAX_PRICE_INTEGER_DIGITS
                    + " 位（DECIMAL(12,2)），收到 " + price);
        }
    }

    public BigDecimal subtotal() {
        return price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }
}
