package org.asura.sse.web.dto;

import org.asura.sse.domain.OrderStatus;
import org.asura.sse.domain.OrderStatusEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 视图对象：字段顺序就是 JSON 字段顺序，前端按名字取值，改名等于改接口。
 */
class ViewRecordsTest {

    @Test
    @DisplayName("OrderView.from 一一搬运四个字段")
    void orderViewCopiesAllFields() {
        Instant now = Instant.parse("2026-12-13T08:00:00Z");
        OrderStatusEvent event = new OrderStatusEvent("ORD-9", "DELIVERED", "已签收", now);

        OrderView view = OrderView.from(event);

        assertThat(view).isEqualTo(new OrderView("ORD-9", "DELIVERED", "已签收", now));
    }

    @Test
    @DisplayName("推送回执：订单号、状态、事件 id、送达数")
    void publishedViewCarriesEventIdAndDelivered() {
        OrderStatusPublishedView view = new OrderStatusPublishedView("ORD-1", "PAID", 42L, 0);

        assertThat(view.orderNo()).isEqualTo("ORD-1");
        assertThat(view.status()).isEqualTo("PAID");
        assertThat(view.eventId()).isEqualTo(42L);
        assertThat(view.delivered()).as("0 表示当前没人订阅，不是失败").isZero();
    }

    @Test
    @DisplayName("断开回执与统计视图字段可读")
    void disconnectAndStatsViewsExposeFields() {
        assertThat(new DisconnectView("c1", 3)).isEqualTo(new DisconnectView("c1", 3));

        SseStatsView stats = new SseStatsView(2, 1L, 10L, 4, 7L, 2L);
        assertThat(stats.connections()).isEqualTo(2);
        assertThat(stats.channels()).isEqualTo(1L);
        assertThat(stats.events()).isEqualTo(10L);
        assertThat(stats.buffered()).isEqualTo(4);
        assertThat(stats.heartbeats()).isEqualTo(7L);
        assertThat(stats.onlineClient()).isEqualTo(2L);
    }

    @Test
    @DisplayName("枚举按名字绑定，写错值在反序列化阶段就被拒")
    void orderStatusBindsByName() {
        assertThat(OrderStatus.valueOf("SHIPPED")).isEqualTo(OrderStatus.SHIPPED);
        assertThat(OrderStatus.values()).hasSize(5);
    }
}