package org.asura.shardingsphere.infrastructure.persistence.converter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单互转：id / 金额 / 状态字符串在两层之间不丢。
 */
class OrderConverterTest {

    @Test
    void convertsEntityToDomain() {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(11L);
        entity.setUserId(3L);
        entity.setOrderNo("SO-11");
        entity.setAmount(new BigDecimal("12.34"));
        entity.setStatus("PAID");
        entity.setCreatedAt(LocalDateTime.of(2026, 1, 2, 3, 4, 5));

        Order order = OrderConverter.toDomain(entity);

        assertThat(order.id()).isEqualTo(11L);
        assertThat(order.status()).isEqualTo(OrderStatus.PAID);
        assertThat(order.createdAt()).isEqualTo(LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    }

    @Test
    void convertsDomainToEntity() {
        Order order = new Order(5L, 6L, "SO-5", new BigDecimal("1.11"), OrderStatus.CANCELLED,
                LocalDateTime.of(2026, 2, 3, 4, 5, 6));

        OrderEntity entity = OrderConverter.toEntity(order);

        assertThat(entity.getOrderId()).isEqualTo(5L);
        assertThat(entity.getStatus()).isEqualTo("CANCELLED");
        assertThat(entity.getAmount()).isEqualByComparingTo("1.11");
        // createdAt 必须先落到实体上再插入，否则生成列 / 分片时间键拿到的是库端默认值
        assertThat(entity.getCreatedAt()).isEqualTo(order.createdAt());
    }

    @Test
    void rejectsUnknownStatusWithRowContext() {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(42L);
        entity.setUserId(3L);
        entity.setOrderNo("SO-42");
        entity.setAmount(BigDecimal.TEN);
        entity.setStatus("REFUNDED");

        // 裸 valueOf 抛出来的只有 No enum constant，看不出是哪条订单
        assertThatThrownBy(() -> OrderConverter.toDomain(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("42")
                .hasMessageContaining("REFUNDED");
    }

    @Test
    void rejectsNullStatusWithRowContext() {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(43L);
        entity.setUserId(3L);
        entity.setOrderNo("SO-43");
        entity.setAmount(BigDecimal.TEN);

        assertThatThrownBy(() -> OrderConverter.toDomain(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("43")
                .hasMessageContaining("状态为空");
    }

    @Test
    void nullEntityConvertsToNull() {
        assertThat(OrderConverter.toDomain(null)).isNull();
    }
}
