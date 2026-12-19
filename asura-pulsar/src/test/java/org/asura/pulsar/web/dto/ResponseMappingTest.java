package org.asura.pulsar.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.asura.pulsar.domain.BilledOrder;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 响应模型的映射：domain 类型不直接出对外 JSON。
 *
 * <p>枚举要以字符串输出（{@code type.name()}），而不是序号——用序号的话，
 * 将来往枚举中间插一个值，历史响应全部含义错位。
 */
@DisplayName("响应 DTO 映射")
class ResponseMappingTest {

    @Test
    @DisplayName("事件视图：把类型转成字符串，其余字段原样")
    void eventViewMapsTypeName() {
        OrderEvent event = new OrderEvent("A1", 2, OrderEventType.PAID, new BigDecimal("8.80"), 1_700_000_000_000L);

        OrderEventView view = OrderEventView.from(event);

        assertThat(view.orderId()).isEqualTo("A1");
        assertThat(view.sequence()).isEqualTo(2);
        assertThat(view.type()).isEqualTo("PAID");
        assertThat(view.amount()).isEqualByComparingTo("8.80");
        assertThat(view.occurredAtEpochMilli()).isEqualTo(1_700_000_000_000L);
    }

    @Test
    @DisplayName("订单视图：状态名 + 总额 + 事件轨迹")
    void orderViewComposes() {
        BilledOrder billed = new BilledOrder("A1", 2, OrderStatus.PAID, new BigDecimal("8.80"));
        List<OrderEvent> events = List.of(
                new OrderEvent("A1", 1, OrderEventType.CREATED, new BigDecimal("8.80"), 1_700_000_000_000L),
                new OrderEvent("A1", 2, OrderEventType.PAID, new BigDecimal("8.80"), 1_700_000_001_000L));

        OrderViewResponse response = OrderViewResponse.of(billed, events);

        assertThat(response.orderId()).isEqualTo("A1");
        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.totalAmount()).isEqualByComparingTo("8.80");
        assertThat(response.events()).extracting(OrderEventView::type).containsExactly("CREATED", "PAID");
    }

    @Test
    @DisplayName("订单视图：审计侧还没收到任何事件时给空数组而不是 null")
    void orderViewToleratesEmptyEvents() {
        OrderViewResponse response =
                OrderViewResponse.of(BilledOrder.initial("A1"), List.of());

        assertThat(response.events()).isEmpty();
        assertThat(response.status()).isEqualTo("NEW");
    }

    @Test
    @DisplayName("发布结果与统计是纯数据载体，字段顺序不能悄悄变")
    void publishResultAndStats() {
        PublishResultResponse result = new PublishResultResponse("persistent://public/default/o", "A1", "1:0:-1:0");
        StatsResponse stats = new StatsResponse(10, 9, 1, 9, 1);

        assertThat(result.topic()).isEqualTo("persistent://public/default/o");
        assertThat(result.key()).isEqualTo("A1");
        assertThat(result.messageId()).isEqualTo("1:0:-1:0");
        assertThat(stats.published()).isEqualTo(10);
        assertThat(stats.billingAccepted()).isEqualTo(9);
        assertThat(stats.billingDropped()).isEqualTo(1);
        assertThat(stats.auditAccepted()).isEqualTo(9);
        assertThat(stats.auditDropped()).isEqualTo(1);
    }
}