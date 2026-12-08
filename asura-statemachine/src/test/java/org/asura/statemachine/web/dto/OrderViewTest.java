package org.asura.statemachine.web.dto;

import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OrderViewTest {

    @Test
    @DisplayName("视图同时给出状态代码与中文描述")
    void mapsStatusAndDescription() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        Order order = new Order("o-1", "NO-1", OrderStatus.SHIPPED, "alice", "备注", now, now);

        OrderView view = OrderView.from(order);

        assertThat(view.orderId()).isEqualTo("o-1");
        assertThat(view.status()).isEqualTo("SHIPPED");
        assertThat(view.statusDescription()).isEqualTo("已发货");
        assertThat(view.remark()).isEqualTo("备注");
    }
}