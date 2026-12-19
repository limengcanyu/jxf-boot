package org.asura.mybatisplus.sharding.jdbc.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void onlyCancelledIsFinal() {
        assertThat(OrderStatus.CANCELLED.isFinal()).isTrue();
        assertThat(OrderStatus.CREATED.isFinal()).isFalse();
        assertThat(OrderStatus.PAID.isFinal()).isFalse();
    }
}