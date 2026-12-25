package org.asura.pulsar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.domain.OrderStatus;
import org.asura.pulsar.exception.OrderEventRejectedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 记账视图：重复投递不改变状态，业务失败不能留下"已处理"痕迹。
 */
class BillingProjectionTest {

    private BillingProjection projection;

    @BeforeEach
    void setUp() {
        projection = new BillingProjection();
    }

    private static OrderEvent event(String orderId, int sequence, OrderEventType type, String amount) {
        return new OrderEvent(orderId, sequence, type, amount == null ? null : new BigDecimal(amount), 1_700_000_000_000L);
    }

    @Test
    @DisplayName("按序号折叠出订单状态与总额")
    void shouldFoldEventsIntoOrder() {
        projection.apply(event("A1", 1, OrderEventType.CREATED, "50.00"));
        projection.apply(event("A1", 2, OrderEventType.PAID, "50.00"));

        assertThat(projection.find("A1").status()).isEqualTo(OrderStatus.PAID);
        assertThat(projection.find("A1").totalAmount()).isEqualByComparingTo("50.00");
        assertThat(projection.acceptedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("重复投递直接丢弃，状态与计数都不变")
    void shouldDropDuplicateWithoutSideEffect() {
        projection.apply(event("A1", 1, OrderEventType.CREATED, "50.00"));
        projection.apply(event("A1", 1, OrderEventType.CREATED, "50.00"));

        assertThat(projection.find("A1").totalAmount()).isEqualByComparingTo("50.00");
        assertThat(projection.acceptedCount()).isEqualTo(1);
        assertThat(projection.droppedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("业务失败抛异常，且该事件不被记为已处理")
    void shouldNotMarkFailedEventAsAccepted() {
        assertThatThrownBy(() -> projection.apply(event("A1", 1, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderEventRejectedException.class);

        assertThat(projection.find("A1")).isNull();
        assertThat(projection.acceptedCount()).isZero();
        assertThat(projection.droppedCount()).isZero();
    }

    @Test
    @DisplayName("失败后同序号重投仍会重新尝试，而不是被当成重复吞掉")
    void shouldRetryFailedEventOnRedelivery() {
        assertThatThrownBy(() -> projection.apply(event("A1", 1, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderEventRejectedException.class);

        // 重投同一条消息：依然失败，而不是"已经处理过"直接返回
        assertThatThrownBy(() -> projection.apply(event("A1", 1, OrderEventType.SHIPPED, null)))
                .isInstanceOf(OrderEventRejectedException.class);
    }

    @Test
    @DisplayName("乱序到达时按序号水位丢弃迟到事件")
    void shouldIgnoreLateEvent() {
        projection.apply(event("A1", 1, OrderEventType.CREATED, "50.00"));
        projection.apply(event("A1", 3, OrderEventType.PAID, "50.00"));
        projection.apply(event("A1", 2, OrderEventType.CREATED, "50.00"));

        assertThat(projection.find("A1").lastSequence()).isEqualTo(3);
        assertThat(projection.droppedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("多个订单互不干扰，all() 按订单号排序")
    void shouldKeepOrdersIndependent() {
        projection.apply(event("B2", 1, OrderEventType.CREATED, "10.00"));
        projection.apply(event("A1", 1, OrderEventType.CREATED, "20.00"));

        assertThat(projection.all())
                .extracting(order -> order.orderId())
                .containsExactly("A1", "B2");
    }

    @Test
    @DisplayName("clear 清空视图与计数")
    void shouldClear() {
        projection.apply(event("A1", 1, OrderEventType.CREATED, "10.00"));
        projection.apply(event("A1", 1, OrderEventType.CREATED, "10.00"));
        assertThat(projection.droppedCount()).as("重复事件要先真的记一笔，clear 才有东西可清").isEqualTo(1);

        projection.clear();

        // 三个字段都要清：只清视图和 accepted、漏掉 dropped 的话，下一次跑测试的
        // droppedCount 会带着上一轮的数字，报表上看着像"这批消息丢了一半"
        assertThat(projection.find("A1")).isNull();
        assertThat(projection.acceptedCount()).isZero();
        assertThat(projection.droppedCount()).isZero();
        assertThat(projection.all()).isEmpty();
    }
}