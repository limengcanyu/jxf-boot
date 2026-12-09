package org.asura.pulsar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 审计流：全量保留、按顺序、重复去掉、快照不可变。
 */
class AuditTrailTest {

    private static OrderEvent event(String orderId, int sequence, OrderEventType type) {
        return new OrderEvent(orderId, sequence, type, new BigDecimal("10.00"), 1_700_000_000_000L + sequence);
    }

    @Test
    @DisplayName("按到达顺序保留全部事件")
    void shouldKeepEventsInArrivalOrder() {
        AuditTrail trail = new AuditTrail();
        trail.append(event("A1", 1, OrderEventType.CREATED));
        trail.append(event("A1", 2, OrderEventType.PAID));

        assertThat(trail.snapshot())
                .extracting(OrderEvent::sequence)
                .containsExactly(1, 2);
    }

    @Test
    @DisplayName("同订单重复事件被丢弃")
    void shouldDropDuplicate() {
        AuditTrail trail = new AuditTrail();
        trail.append(event("A1", 1, OrderEventType.CREATED));
        trail.append(event("A1", 1, OrderEventType.CREATED));

        assertThat(trail.snapshot()).hasSize(1);
        assertThat(trail.droppedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("按订单号过滤出自己的轨迹")
    void shouldFilterByOrderId() {
        AuditTrail trail = new AuditTrail();
        trail.append(event("A1", 1, OrderEventType.CREATED));
        trail.append(event("B2", 1, OrderEventType.CREATED));

        assertThat(trail.of("A1")).singleElement().extracting(OrderEvent::orderId).isEqualTo("A1");
    }

    @Test
    @DisplayName("snapshot 返回不可变副本，外部修改不影响内部")
    void shouldReturnImmutableSnapshot() {
        AuditTrail trail = new AuditTrail();
        trail.append(event("A1", 1, OrderEventType.CREATED));

        List<OrderEvent> snapshot = trail.snapshot();

        assertThatThrownBy(() -> snapshot.add(event("A1", 2, OrderEventType.PAID)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("clear 清空事件与计数")
    void shouldClear() {
        AuditTrail trail = new AuditTrail();
        trail.append(event("A1", 1, OrderEventType.CREATED));

        trail.clear();

        assertThat(trail.snapshot()).isEmpty();
        assertThat(trail.acceptedCount()).isZero();
    }
}