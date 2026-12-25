package org.asura.shardingsphere.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import org.asura.shardingsphere.exception.ConflictException;

/**
 * 订单（分片逻辑表 {@code t_order} 的领域对象）。
 *
 * <p>id 为 null 表示尚未落库，由分片层的雪花算法生成后回填。
 */
public record Order(Long id, Long userId, String orderNo, BigDecimal amount, OrderStatus status, LocalDateTime createdAt) {

    /** 金额上限，与物理列 {@code amount DECIMAL(12,2)} 对齐：10 位整数 + 2 位小数，不含。 */
    public static final BigDecimal AMOUNT_LIMIT = new BigDecimal("10000000000.00");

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
        if (amount.compareTo(AMOUNT_LIMIT) >= 0) {
            // 不挡的话会一路走到 MySQL 报 "Out of range value for column 'amount'"，对外是 500
            throw new IllegalArgumentException("金额超出范围：最多 10 位整数 + 2 位小数，收到的是 "
                    + amount.toPlainString());
        }
        if (status == null) {
            throw new IllegalArgumentException("订单状态不能为空");
        }
    }

    public static Order create(String orderNo, Long userId, BigDecimal amount) {
        // 截到微秒：物理列是 DATETIME(6)。不截的话 Linux 上 LocalDateTime.now() 带纳秒尾数，
        // 落库被 MySQL 截断，接口先返回带纳秒的值、再查一次变成截断后的值，两次不一样；
        // macOS 的时钟精度本来就只到微秒，所以这个偏差只在 Linux runner 上暴露。
        return new Order(null, userId, orderNo, amount, OrderStatus.CREATED,
                LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
    }

    /**
     * 取消：幂等，已取消再取消仍返回自身；已支付则拒绝。
     */
    public Order cancel() {
        if (status == OrderStatus.PAID) {
            // 状态机不允许：调用方要换指令（退款/撤单），不是服务挂了，所以是 409 而不是 500
            throw new ConflictException("已支付订单不能取消：" + orderNo);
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
