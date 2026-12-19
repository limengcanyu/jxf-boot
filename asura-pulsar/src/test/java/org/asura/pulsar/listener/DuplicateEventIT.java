package org.asura.pulsar.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.domain.OrderStatus;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 至少一次投递的实际后果：同一条消息会来第二遍。
 *
 * <p>这里用"同一个 (订单号, 序号) 发两次"模拟重投。计数断言用差值而不是绝对值——
 * 同一个 Spring 上下文里的其他测试也会让计数增长，按绝对值断言会因为执行顺序不同而红。</p>
 */
class DuplicateEventIT extends AbstractOrderEventIT {

    @Test
    @DisplayName("重复事件被幂等表丢弃，订单状态与金额不变")
    void shouldIgnoreDuplicateEvent() {
        String orderId = "DUP-" + UUID.randomUUID();
        int droppedBefore = billing.droppedCount();
        int acceptedBefore = billing.acceptedCount();

        OrderEvent event = OrderEvent.of(orderId, 1, OrderEventType.CREATED, new BigDecimal("66.00"));
        publisher.publish(event);
        publisher.publish(event);

        Wait.until(() -> billing.droppedCount() >= droppedBefore + 1,
                Duration.ofSeconds(20), "第二条重复事件应被幂等表丢弃");

        assertThat(billing.find(orderId).status()).isEqualTo(OrderStatus.CREATED);
        assertThat(billing.find(orderId).totalAmount()).isEqualByComparingTo("66.00");
        assertThat(billing.acceptedCount() - acceptedBefore).isEqualTo(1);
    }

    @Test
    @DisplayName("迟到的小序号事件不会把水位倒回去")
    void shouldIgnoreLateEvent() {
        String orderId = "DUP-" + UUID.randomUUID();
        int droppedBefore = billing.droppedCount();

        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.CREATED, new BigDecimal("30.00")));
        publisher.publish(OrderEvent.of(orderId, 3, OrderEventType.PAID, new BigDecimal("30.00")));
        publisher.publish(OrderEvent.of(orderId, 2, OrderEventType.CREATED, new BigDecimal("30.00")));

        Wait.until(() -> billing.droppedCount() >= droppedBefore + 1,
                Duration.ofSeconds(20), "迟到的 seq=2 应被丢弃");

        assertThat(billing.find(orderId).lastSequence()).isEqualTo(3);
        assertThat(billing.find(orderId).status()).isEqualTo(OrderStatus.PAID);
    }
}