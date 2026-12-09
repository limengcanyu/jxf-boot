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
 * 端到端：发一串订单事件，记账视图最终折叠到 SHIPPED，审计流按顺序收到全部事件。
 *
 * <p>验证的是"两个订阅各自独立消费同一 topic"，这是 Pulsar 与队列模型最本质的区别。</p>
 */
class OrderFlowIT extends AbstractOrderEventIT {

    @Test
    @DisplayName("CREATED → PAID → SHIPPED 后记账视图与审计流都完整")
    void shouldProjectAndAuditWholeFlow() {
        String orderId = "IT-" + UUID.randomUUID();

        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.CREATED, new BigDecimal("120.00")));
        publisher.publish(OrderEvent.of(orderId, 2, OrderEventType.PAID, new BigDecimal("120.00")));
        publisher.publish(OrderEvent.of(orderId, 3, OrderEventType.SHIPPED, null));

        Wait.until(() -> billing.find(orderId) != null
                        && billing.find(orderId).status() == OrderStatus.SHIPPED,
                Duration.ofSeconds(20), "记账视图应折叠到 SHIPPED");

        assertThat(billing.find(orderId).totalAmount()).isEqualByComparingTo("120.00");
        assertThat(billing.find(orderId).lastSequence()).isEqualTo(3);

        Wait.until(() -> audit.of(orderId).size() == 3, Duration.ofSeconds(20), "审计流应收到三条事件");
        assertThat(audit.of(orderId))
                .extracting(OrderEvent::sequence)
                .containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("同一个 topic 的两个订阅各收到一份，互不影响各自的位点")
    void shouldDeliverToBothSubscriptions() {
        String orderId = "IT-" + UUID.randomUUID();

        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.CREATED, new BigDecimal("9.90")));

        Wait.until(() -> billing.find(orderId) != null, Duration.ofSeconds(20), "billing 订阅应收到事件");
        Wait.until(() -> !audit.of(orderId).isEmpty(), Duration.ofSeconds(20), "audit 订阅也应收到同一事件");

        assertThat(billing.find(orderId).status()).isEqualTo(OrderStatus.CREATED);
        assertThat(audit.of(orderId)).hasSize(1);
    }
}