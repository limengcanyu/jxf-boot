package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.converter;

import java.math.BigDecimal;
import java.time.Instant;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderConverterTest {

    private final OrderConverter converter = new OrderConverter();

    @Test
    void newOrderKeepsIdNullSoMpSkipsTheColumn() {
        OrderEntity entity = converter.toEntity(Order.create("SO-1", 1L, new BigDecimal("12.30")));

        assertThat(entity.getId()).isNull();
        assertThat(entity.getOrderNo()).isEqualTo("SO-1");
        assertThat(entity.getUserId()).isEqualTo(1L);
        assertThat(entity.getStatus()).isEqualTo("CREATED");
    }

    @Test
    void persistedOrderRoundTripsThroughEntity() {
        Order order = new Order(99L, "SO-2", 3L, new BigDecimal("7.00"), OrderStatus.PAID, Instant.EPOCH);

        Order roundTrip = converter.toDomain(converter.toEntity(order));

        assertThat(roundTrip).isEqualTo(order);
    }

    @Test
    void unknownStatusFailsFastInsteadOfSilentlyDefaulting() {
        OrderEntity entity = new OrderEntity();
        entity.setStatus("NOT_A_STATUS");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> converter.toDomain(entity))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
