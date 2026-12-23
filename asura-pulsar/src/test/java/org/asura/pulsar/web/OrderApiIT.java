package org.asura.pulsar.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层：发布用 202、查不到的订单用 404、参数非法用 400。
 *
 * <p>状态码本身就是契约的一部分——202 表示"消息已入队但还没消费完"，
 * 调用方据此决定是轮询查询还是当成已完成。</p>
 */
@AutoConfigureMockMvc
class OrderApiIT extends AbstractOrderEventIT {

    private int publishedCount() throws Exception {
        String json = mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.<Integer>read(json, "$.published");
    }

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
    @DisplayName("CREATED 不给金额：400 直接打回，且事件没有进 broker")
    void shouldReturnBadRequestWhenAmountMissingForCreated() throws Exception {
        String body = """
                {"orderId":"API-%s","sequence":1,"type":"CREATED"}
                """.formatted(UUID.randomUUID());

        int publishedBefore = publishedCount();
        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("amount")));
        // 拦在边界上的意义就在这里：不拦的话是 202 + 一条注定进死信的消息
        assertThat(publishedCount()).isEqualTo(publishedBefore);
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

    @Test
    @DisplayName("路径不存在：404 也是 ProblemDetail，不是 Spring 默认的英文体")
    void shouldReturnProblemDetailForUnknownPath() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"))
                // 改前这里回的是 {"timestamp","status","error":"Not Found","path"}
                .andExpect(jsonPath("$.timestamp").doesNotExist())
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @DisplayName("动词不对：405 也是 ProblemDetail，并说明该路径支持什么")
    void shouldReturnProblemDetailForWrongMethod() throws Exception {
        mockMvc.perform(delete("/api/stats"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("DELETE")))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @DisplayName("Content-Type 不对：415 也是 ProblemDetail，点名收到的类型")
    void shouldReturnProblemDetailForWrongContentType() throws Exception {
        mockMvc.perform(post("/api/orders").contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("Content-Type 不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("text/plain")))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @DisplayName("坏 JSON：400 与参数校验失败的 400 同一套形状")
    void shouldReturnProblemDetailForUnreadableBody() throws Exception {
        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体不合法"))
                .andExpect(jsonPath("$.detail").value("请求体缺失或不是合法的 JSON"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @DisplayName("Accept 满足不了：406 的 body 不再是空的")
    void shouldReturnNotAcceptableWithBody() throws Exception {
        mockMvc.perform(get("/api/stats").accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.title").value("无法满足 Accept"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("无法满足")));
    }
}