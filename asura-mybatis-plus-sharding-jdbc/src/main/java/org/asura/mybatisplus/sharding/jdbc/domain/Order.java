package org.asura.mybatisplus.sharding.jdbc.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 订单。
 *
 * <p>没有 id 的订单是"还没落库"的订单：分片之后主键由 ShardingSphere 的雪花算法生成，
 * 应用侧拿不到、也不该自己造，所以 {@link #create} 永远返回 {@code id == null}。
 */
public record Order(Long id,
                    String orderNo,
                    Long userId,
                    BigDecimal amount,
                    OrderStatus status,
                    Instant createdAt) {

    /** 金额上限，与物理列 {@code amount DECIMAL(12,2)} 对齐：10 位整数 + 2 位小数，不含。 */
    public static final BigDecimal AMOUNT_LIMIT = new BigDecimal("10000000000.00");

    public Order {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空，它是分库键");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount 必须大于 0");
        }
        if (amount.compareTo(AMOUNT_LIMIT) >= 0) {
            throw new IllegalArgumentException("amount 超出范围：最多 10 位整数 + 2 位小数，收到的是 "
                    + amount.toPlainString());
        }
        if (status == null) {
            status = OrderStatus.CREATED;
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public static Order create(String orderNo, Long userId, BigDecimal amount) {
        return new Order(null, orderNo, userId, amount, OrderStatus.CREATED, Instant.now());
    }

    public boolean isCancelled() {
        return status.isFinal();
    }

    /**
     * 取消订单，幂等：已取消的订单原样返回，不产生新的状态跳转。
     */
    public Order cancel() {
        if (isCancelled()) {
            return this;
        }
        return new Order(id, orderNo, userId, amount, OrderStatus.CANCELLED, createdAt);
    }
}
