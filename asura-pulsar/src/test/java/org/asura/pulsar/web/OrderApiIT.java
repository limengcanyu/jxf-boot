package org.asura.pulsar.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.asura.pulsar.listener.AbstractOrderEventIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HTTP 层：发布用 202、查不到的订单用 404、参数非法用 400。
 *
 * <p>状态码本身就是契约的一部分——202 表示"消息已入队但还没消费完"，
 * 调用方据此决定是轮询查询还是当成已完成。</p>
 */
@AutoConfigureMockMvc
class OrderApiIT extends AbstractOrderEventIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("发布事件返回 202 并带上 topic、key、messageId")
    void shouldReturnAcceptedOnPublish() throws Exception {
        String body = """
                {"orderId":"API-%s","sequence":1,"type":"CREATED","amount":12.30}
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.topic").value(topics.orderTopic()))
                .andExpect(jsonPath("$.messageId").isNotEmpty());
    }

    @Test
    @DisplayName("查不到的订单返回 404，说明事件可能还在队列里")
    void shouldReturnNotFoundForUnknownOrder() throws Exception {
        mockMvc.perform(get("/api/orders/{orderId}", "NOPE-" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("订单不存在"));
    }

    @Test
    @DisplayName("订单号为空返回 400")
    void shouldReturnBadRequestForBlankOrderId() throws Exception {
        String body = """
                {"orderId":"","sequence":1,"type":"CREATED","amount":1.00}
                """;

        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"));
    }

    @Test
    @DisplayName("序号为 0 返回 400")
    void shouldReturnBadRequestForZeroSequence() throws Exception {
        String body = """
                {"orderId":"API-1","sequence":0,"type":"CREATED","amount":1.00}
                """;

        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("统计接口返回两套计数")
    void shouldExposeStats() throws Exception {
        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").isNumber())
                .andExpect(jsonPath("$.billingAccepted").isNumber())
                .andExpect(jsonPath("$.auditAccepted").isNumber());
    }
}