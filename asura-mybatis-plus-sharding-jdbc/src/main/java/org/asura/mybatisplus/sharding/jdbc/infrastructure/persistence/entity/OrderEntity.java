package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 逻辑表 {@code t_order} 的映射。
 *
 * <p>主键这里必须用 {@link IdType#AUTO}，不能用 MP 默认的 {@code ASSIGN_ID}：
 * 后者会让 MP 自己生成一个雪花 ID 塞进 INSERT 语句，分片层的 keyGenerator 就再也不会介入，
 * 而且这个 ID 不受分片层控制，跨库唯一性全靠两台机器别撞——正是分片场景最不该做的事。
 * 用 AUTO 时 MP 只把字段留空、让数据库（这里是 ShardingSphere）给值，再把 generated keys 回填回来。
 *
 * <p>还要显式写 {@code value = "order_id"}：MP 的默认列名是 {@code id}，而分片表的主键叫
 * {@code order_id}，不写会报 {@code Unknown column 'id' in 'field list'}。
 */
@TableName("t_order")
public class OrderEntity {

    @TableId(value = "order_id", type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private Long userId;

    private BigDecimal amount;

    private String status;

    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
