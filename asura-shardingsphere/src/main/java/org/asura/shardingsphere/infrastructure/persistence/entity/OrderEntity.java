package org.asura.shardingsphere.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * {@code t_order} 的持久化对象。
 *
 * <p>{@code @TableId} 必须显式写列名：只给 {@code type} 时 MP 会按属性名生成 {@code id} 列，
 * 而物理列叫 {@code order_id}，直接 {@code Unknown column 'id'}。
 *
 * <p>主键用 {@code ASSIGN_ID} 让 MP 自己造雪花：这个模块要在五套规格下共用同一份代码，
 * 而广播表、单表、读写分离这几套没有分片层的 keyGenerator，主键只能由应用侧生成。
 * "主键交给分片层生成并回填"的写法在 {@code asura-mybatis-plus-sharding-jdbc} 里演示。
 */
@TableName("t_order")
public class OrderEntity {

    @TableId(value = "order_id", type = IdType.ASSIGN_ID)
    private Long orderId;

    private Long userId;

    private String orderNo;

    private BigDecimal amount;

    private String status;

    private LocalDateTime createdAt;

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
