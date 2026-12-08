package org.asura.statemachine.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OrderTest {

    @Test
    @DisplayName("变更状态返回新实例，原对象不被修改")
    void withStatusReturnsNewInstance() {
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        Order original = new Order("o-1", "NO-1", OrderStatus.CREATED, "alice", "备注", createdAt, createdAt);

        Order paid = original.withStatus(OrderStatus.PAID, Instant.parse("2026-01-02T00:00:00Z"));

        assertThat(original.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
        assertThat(paid.orderId()).isEqualTo("o-1");
        assertThat(paid.createdAt()).isEqualTo(createdAt);
        assertThat(paid.updatedAt()).isAfter(createdAt);
    }
}