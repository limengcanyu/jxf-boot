package org.asura.shardingsphere.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单（分片逻辑表 {@code t_order} 的领域对象）。
 *
 * <p>id 为 null 表示尚未落库，由分片层的雪花算法生成后回填。
 */
public record Order(Long id, Long userId, String orderNo, BigDecimal amount, OrderStatus status, LocalDateTime createdAt) {

    public Order {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("订单号不能为空");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("用户 ID 必须为正数");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("金额必须为正数");
        }
        if (status == null) {
            throw new IllegalArgumentException("订单状态不能为空");
        }
    }

    public static Order create(String orderNo, Long userId, BigDecimal amount) {
        return new Order(null, userId, orderNo, amount, OrderStatus.CREATED, LocalDateTime.now());
    }

    /**
     * 取消：幂等，已取消再取消仍返回自身；已支付则拒绝。
     */
    public Order cancel() {
        if (status == OrderStatus.PAID) {
            throw new IllegalStateException("已支付订单不能取消");
        }
        if (status == OrderStatus.CANCELLED) {
            return this;
        }
        return new Order(id, userId, orderNo, amount, OrderStatus.CANCELLED, createdAt);
    }

    public Order withId(Long newId) {
        return new Order(newId, userId, orderNo, amount, status, createdAt);
    }

    public boolean isCancelled() {
        return status == OrderStatus.CANCELLED;
    }
}
