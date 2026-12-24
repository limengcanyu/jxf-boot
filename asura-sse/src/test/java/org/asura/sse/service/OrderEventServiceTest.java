package org.asura.sse.service;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.domain.OrderStatusEvent;
import org.asura.sse.domain.SseEvent;
import org.asura.sse.exception.OrderNotFoundException;
import org.asura.sse.service.SseBroadcaster.PublishOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单服务：改状态与推送必须是同一次调用里的两件事，漏掉推送或推送错频道，前端就"看起来卡住了"。
 */
class OrderEventServiceTest {

    private final SseBroadcaster broadcaster = mock(SseBroadcaster.class);
    private final OrderEventService service = new OrderEventService(broadcaster);

    @Test
    @DisplayName("启动即有两条演示订单，按订单号排序")
    void resetSeedsTwoOrdersSorted() {
        List<OrderStatusEvent> orders = service.findAll();

        assertThat(orders).extracting(OrderStatusEvent::orderNo).containsExactly("ORD-1", "ORD-2");
        assertThat(orders).extracting(OrderStatusEvent::status).containsExactly("CREATED", "PAID");
        assertThat(orders).allSatisfy(order -> {
            assertThat(order.remark()).isNull();
            assertThat(order.updatedAt()).isNotNull();
        });
    }

    @Test
    @DisplayName("查单个订单；不存在抛 OrderNotFoundException（映射 404）")
    void findReturnsOrderOrThrows() {
        assertThat(service.find("ORD-2").status()).isEqualTo("PAID");

        assertThatThrownBy(() -> service.find("ORD-X"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("ORD-X");
    }

    @Test
    @DisplayName("改状态：先落状态，再按 orders/order-status 推一条，并把事件 id 与送达数回给调用方")
    void updateStatusPersistsAndPublishes() {
        OrderStatusEvent published = new OrderStatusEvent("ORD-1", "SHIPPED", "顺丰", Instant.now());
        when(broadcaster.publish(eq(OrderEventService.CHANNEL), eq(OrderEventService.EVENT_TYPE), any()))
                .thenReturn(new PublishOutcome(new SseEvent(7L, "orders", "order-status", published, Instant.now()), 2, 1));

        OrderEventService.PublishResult result = service.updateStatus("ORD-1", OrderStatus.SHIPPED, "顺丰");

        assertThat(result.event().orderNo()).isEqualTo("ORD-1");
        assertThat(result.event().status()).isEqualTo("SHIPPED");
        assertThat(result.event().remark()).isEqualTo("顺丰");
        assertThat(result.eventId()).isEqualTo(7L);
        assertThat(result.delivered()).isEqualTo(1);
        // 状态真的落了，后续查询能看到
        assertThat(service.find("ORD-1").status()).isEqualTo("SHIPPED");

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(broadcaster).publish(eq("orders"), eq("order-status"), payload.capture());
        assertThat(payload.getValue()).isEqualTo(result.event());
    }

    @Test
    @DisplayName("改不存在的订单抛 404，且一条事件都不发")
    void updateUnknownOrderThrowsWithoutPublishing() {
        assertThatThrownBy(() -> service.updateStatus("ORD-X", OrderStatus.PAID, null))
                .isInstanceOf(OrderNotFoundException.class);

        verify(broadcaster, never()).publish(any(), any(), any());
    }

    @Test
    @DisplayName("updatedAt 是变更时刻，不是查询时刻：两次查询之间不变，且等于改状态那一刻")
    void updatedAtIsChangeTimeNotQueryTime() throws Exception {
        Instant before = service.find("ORD-1").updatedAt();
        Thread.sleep(20);
        Instant after = service.find("ORD-1").updatedAt();
        assertThat(after).as("没人改状态，两次查询的 updatedAt 必须一样").isEqualTo(before);

        when(broadcaster.publish(any(), any(), any()))
                .thenReturn(new PublishOutcome(new SseEvent(1L, "orders", "order-status", "x", Instant.now()), 0, 0));
        Instant changedAt = Instant.now();
        service.updateStatus("ORD-1", OrderStatus.SHIPPED, null);

        Instant stored = service.find("ORD-1").updatedAt();
        assertThat(stored).isAfterOrEqualTo(changedAt);
        assertThat(service.findAll()).filteredOn(order -> order.orderNo().equals("ORD-1"))
                .singleElement()
                .extracting(OrderStatusEvent::updatedAt)
                .as("列表与详情必须给同一个时刻")
                .isEqualTo(stored);
    }

    @Test
    @DisplayName("改状态带的备注要落库：详情与列表都查得到，不只是推给前端的那一条事件里有")
    void remarkIsPersistedWithStatus() {
        when(broadcaster.publish(any(), any(), any()))
                .thenReturn(new PublishOutcome(new SseEvent(1L, "orders", "order-status", "x", Instant.now()), 0, 0));

        service.updateStatus("ORD-2", OrderStatus.CANCELLED, "客户超时未付");

        assertThat(service.find("ORD-2").remark()).isEqualTo("客户超时未付");
        assertThat(service.findAll()).filteredOn(order -> order.orderNo().equals("ORD-2"))
                .singleElement()
                .extracting(OrderStatusEvent::remark)
                .isEqualTo("客户超时未付");
    }

    @Test
    @DisplayName("reset 真的清空，再放回两条种子：演示接口不该把调用方自己塞进去的订单留下")
    @SuppressWarnings("unchecked")
    void resetClearsInsteadOfOverwritingOnlySeeds() {
        Map<String, OrderEventService.OrderState> orders =
                (Map<String, OrderEventService.OrderState>) ReflectionTestUtils.getField(service, "orders");
        orders.put("ORD-EXTRA", new OrderEventService.OrderState(OrderStatus.CREATED, null, Instant.now()));

        service.reset();

        assertThat(service.findAll()).extracting(OrderStatusEvent::orderNo).containsExactly("ORD-1", "ORD-2");
    }

    @Test
    @DisplayName("reset 把改动过的状态清回演示数据")
    void resetRestoresSeedData() {
        when(broadcaster.publish(any(), any(), any()))
                .thenReturn(new PublishOutcome(new SseEvent(1L, "orders", "order-status", "x", Instant.now()), 0, 0));
        service.updateStatus("ORD-1", OrderStatus.CANCELLED, "用户取消");

        service.reset();

        assertThat(service.find("ORD-1").status()).isEqualTo("CREATED");
        assertThat(service.findAll()).hasSize(2);
    }
}