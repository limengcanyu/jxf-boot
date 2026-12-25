package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.asura.kafka.service.EventTracker;
import org.asura.kafka.service.OrderEventPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 下单接口与查询接口。
 *
 * <p>重点：写操作用 POST（GET 会被浏览器预取/爬虫重复触发），返回 202 而不是 200，
 * 投递失败必须是 503（调用方可重试）而不是 500。
 */
class OrderEventControllerTest {

    private final OrderEventPublisher publisher = mock(OrderEventPublisher.class);
    private final EventTracker tracker = mock(EventTracker.class);

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new OrderEventController(publisher, tracker))
            .setControllerAdvice(new ApiExceptionHandler())
            .setMessageConverters(
                    new StringHttpMessageConverter(StandardCharsets.UTF_8),
                    new MappingJackson2HttpMessageConverter())
            .build();

    @Test
    @DisplayName("POST 返回 202 与原样事件，orderId 由调用方指定时保留")
    void publishReturnsAccepted() throws Exception {
        String body = mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"orderId\":\"o-1\",\"itemName\":\"机械键盘\",\"quantity\":2,\"amount\":599.00}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderId").value("o-1"))
                .andExpect(jsonPath("$.itemName").value("机械键盘"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("机械键盘");

        ArgumentCaptor<OrderEvent> captor = ArgumentCaptor.forClass(OrderEvent.class);
        verify(publisher).publish(captor.capture());
        OrderEvent sent = captor.getValue();
        assertThat(sent.orderId()).isEqualTo("o-1");
        assertThat(sent.itemName()).isEqualTo("机械键盘");
        assertThat(sent.quantity()).isEqualTo(2);
        assertThat(sent.amount()).isEqualByComparingTo("599.00");
    }

    @Test
    @DisplayName("orderId 缺省或空白时服务端生成 UUID，不让消息 key 变成空串")
    void generatesOrderIdWhenBlank() throws Exception {
        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"orderId\":\"  \",\"itemName\":\"椅子\",\"quantity\":1,\"amount\":10.00}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderId").isNotEmpty());

        ArgumentCaptor<OrderEvent> captor = ArgumentCaptor.forClass(OrderEvent.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().orderId()).isNotBlank().hasSize(36);
    }

    @Test
    @DisplayName("必填缺失/件数为 0/金额过小 → 400，detail 带字段名")
    void validationFailureReturns400() throws Exception {
        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"itemName\":\"\",\"quantity\":0,\"amount\":0.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    @DisplayName("投递失败 → 503（暂时不可用，可重试），不是 500")
    void publishFailureReturns503() throws Exception {
        doThrow(new OrderEventPublishException("等待 Kafka 确认超时"))
                .when(publisher).publish(any());

        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"itemName\":\"键盘\",\"quantity\":1,\"amount\":1.00}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("消息投递失败"))
                .andExpect(jsonPath("$.detail").value(containsString("超时")));
    }

    @Test
    @DisplayName("GET 返回已处理事件列表（空列表也是 200）")
    void listsProcessed() throws Exception {
        when(tracker.processed()).thenReturn(List.of());

        mockMvc.perform(get("/api/order-events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("GET 已处理列表原样透传 tracker 的内容（不是恒空列表）")
    void listsProcessedPassesThrough() throws Exception {
        OrderEvent event = new OrderEvent("o-1", "键盘", 1, new java.math.BigDecimal("9.90"));
        when(tracker.processed()).thenReturn(List.of(event));

        mockMvc.perform(get("/api/order-events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderId").value("o-1"))
                .andExpect(jsonPath("$[0].itemName").value("键盘"))
                .andExpect(jsonPath("$[0].quantity").value(1));
    }

    @Test
    @DisplayName("GET dead-letters 返回事件与原因")
    void listsDeadLetters() throws Exception {
        when(tracker.deadLetters()).thenReturn(List.of(new EventTracker.DeadLetter(
                "o-9", "{\"orderId\":\"o-9\",\"quantity\":0}", "订单数量非法")));

        mockMvc.perform(get("/api/order-events/dead-letters"))
                .andExpect(status().isOk())
                // record 只按组件序列化：orderId() 是 Java 层便捷方法，不会出现在 JSON 里
                .andExpect(jsonPath("$[0].key").value("o-9"))
                .andExpect(jsonPath("$[0].payload").value("{\"orderId\":\"o-9\",\"quantity\":0}"))
                .andExpect(jsonPath("$[0].reason").value("订单数量非法"));
    }
}
