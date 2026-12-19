package org.asura.pulsar.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.apache.pulsar.client.api.MessageId;
import org.asura.pulsar.config.PulsarTopics;
import org.asura.pulsar.domain.BilledOrder;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.domain.OrderStatus;
import org.asura.pulsar.exception.OrderNotFoundException;
import org.asura.pulsar.service.AuditTrail;
import org.asura.pulsar.service.BillingProjection;
import org.asura.pulsar.service.OrderEventPublisher;
import org.asura.pulsar.web.dto.OrderViewResponse;
import org.asura.pulsar.web.dto.PlaceOrderRequest;
import org.asura.pulsar.web.dto.PublishResultResponse;
import org.asura.pulsar.web.dto.StatsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 控制器用真的内存视图 + mock 的发送器，把"发出去之后的读路径"整条串起来。
 *
 * <p>重点是两处容易写错的语义：发布返回 202 而非 200（消息入队 ≠ 业务完成）；
 * {@code /audit} 里审计流有、记账视图还没有的订单要用 {@code initial} 兜底，
 * 否则两个订阅的消费进度稍有差异，这个接口就会 500。
 */
@DisplayName("OrderController：发布与两种读视图")
class OrderControllerTest {

    private static final String ORDER_TOPIC = "persistent://public/default/asura-orders";

    private final OrderEventPublisher publisher = mock(OrderEventPublisher.class);
    private final BillingProjection billing = new BillingProjection();
    private final AuditTrail audit = new AuditTrail();
    private final PulsarTopics topics =
            new PulsarTopics(ORDER_TOPIC, ORDER_TOPIC + "-dlq", "billing", "audit");
    private final OrderController controller = new OrderController(publisher, billing, audit, topics);

    private final MessageId messageId = mock(MessageId.class);

    @BeforeEach
    void setUp() {
        when(messageId.toString()).thenReturn("1:0:-1:0");
        when(publisher.publish(any())).thenReturn(messageId);
    }

    @Test
    @DisplayName("发布返回 202，带上 topic、key、messageId")
    void shouldReturnAccepted() {
        ResponseEntity<PublishResultResponse> response =
                controller.place(new PlaceOrderRequest("A1", 1, OrderEventType.CREATED, new BigDecimal("12.30")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().topic()).isEqualTo(ORDER_TOPIC);
        assertThat(response.getBody().key()).isEqualTo("A1");
        assertThat(response.getBody().messageId()).isEqualTo("1:0:-1:0");
    }

    @Test
    @DisplayName("请求体被翻译成领域事件：序号、类型、金额都要原样带过去")
    void shouldTranslateRequestToEvent() {
        controller.place(new PlaceOrderRequest("A2", 5, OrderEventType.PAID, new BigDecimal("7.70")));

        org.mockito.ArgumentCaptor<OrderEvent> captor = org.mockito.ArgumentCaptor.forClass(OrderEvent.class);
        verify(publisher).publish(captor.capture());
        OrderEvent event = captor.getValue();
        assertThat(event.orderId()).isEqualTo("A2");
        assertThat(event.sequence()).isEqualTo(5);
        assertThat(event.type()).isEqualTo(OrderEventType.PAID);
        assertThat(event.amount()).isEqualByComparingTo("7.70");
    }

    @Test
    @DisplayName("列表接口返回记账视图的全部订单，按订单号排序")
    void shouldListBillingOrders() {
        billing.apply(event("B2", 1, OrderEventType.CREATED, "2.00"));
        billing.apply(event("B1", 1, OrderEventType.CREATED, "1.00"));

        assertThat(controller.orders())
                .extracting(BilledOrder::orderId)
                .containsExactly("B1", "B2");
    }

    @Test
    @DisplayName("单订单视图同时给记账状态与审计轨迹")
    void shouldComposeViewFromBothSubscriptions() {
        billing.apply(event("C1", 1, OrderEventType.CREATED, "3.00"));
        audit.append(event("C1", 1, OrderEventType.CREATED, "3.00"));

        OrderViewResponse view = controller.order("C1");

        assertThat(view.orderId()).isEqualTo("C1");
        assertThat(view.status()).isEqualTo("CREATED");
        assertThat(view.totalAmount()).isEqualByComparingTo("3.00");
        assertThat(view.events()).hasSize(1);
    }

    @Test
    @DisplayName("记账视图还没有这个订单时抛 OrderNotFoundException（对应 404）")
    void shouldThrowWhenOrderUnknown() {
        assertThatThrownBy(() -> controller.order("MISSING"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("MISSING");
    }

    @Test
    @DisplayName("/audit 按订单号去重；记账视图缺这个订单时用 initial 兜底而不是 500")
    void auditEndpointShouldDistinctAndFallback() {
        audit.append(event("D1", 1, OrderEventType.CREATED, "4.00"));
        audit.append(event("D1", 2, OrderEventType.PAID, "4.00"));
        audit.append(event("D2", 1, OrderEventType.CREATED, "5.00"));
        billing.apply(event("D1", 1, OrderEventType.CREATED, "4.00"));

        List<OrderViewResponse> views = controller.audit();

        assertThat(views).extracting(OrderViewResponse::orderId).containsExactly("D1", "D2");
        assertThat(views.get(0).events()).as("同一订单的两条事件都要在轨迹里").hasSize(2);
        assertThat(views.get(1).status())
                .as("还没消费到的订单给 NEW，不能让整个接口报错")
                .isEqualTo(OrderStatus.NEW.name());
        assertThat(views.get(1).totalAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("统计接口把发送量与两个订阅各自的接受/丢弃数分开")
    void shouldReportStats() {
        when(publisher.publishedCount()).thenReturn(9);
        billing.apply(event("E1", 1, OrderEventType.CREATED, "1.00"));
        billing.apply(event("E1", 1, OrderEventType.CREATED, "1.00"));
        audit.append(event("E1", 1, OrderEventType.CREATED, "1.00"));

        StatsResponse stats = controller.stats();

        assertThat(stats.published()).isEqualTo(9);
        assertThat(stats.billingAccepted()).isEqualTo(1);
        assertThat(stats.billingDropped()).isEqualTo(1);
        assertThat(stats.auditAccepted()).isEqualTo(1);
        assertThat(stats.auditDropped()).isZero();
    }

    @Test
    @DisplayName("清空视图只清本地状态，不动 broker")
    void shouldResetViews() {
        billing.apply(event("F1", 1, OrderEventType.CREATED, "1.00"));
        audit.append(event("F1", 1, OrderEventType.CREATED, "1.00"));

        controller.reset();

        assertThat(billing.all()).isEmpty();
        assertThat(audit.snapshot()).isEmpty();
        assertThat(billing.acceptedCount()).isZero();
    }

    private static OrderEvent event(String orderId, int sequence, OrderEventType type, String amount) {
        return new OrderEvent(orderId, sequence, type, new BigDecimal(amount), 1_700_000_000_000L);
    }
}