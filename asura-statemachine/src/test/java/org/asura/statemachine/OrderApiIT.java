package org.asura.statemachine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单状态机 HTTP 行为测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderApiIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("创建订单：客户端传的 orderId 不可信，服务端必须自己生成")
    void createIgnoresClientOrderId() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": "CLIENT-FORGED-ID", "orderNo": "NO-1", "createdBy": "alice"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value(org.hamcrest.Matchers.not("CLIENT-FORGED-ID")))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    @DisplayName("对不存在的订单发事件：404，而不是 400")
    void eventOnUnknownOrderIsNotFound() throws Exception {
        mockMvc.perform(post("/api/orders/{id}/events", "NOT-EXISTS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"PAY\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("非法转换：409，并告知当前可执行的事件")
    void illegalTransitionTellsAllowedEvents() throws Exception {
        String orderId = createOrder();

        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"SHIP\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.allowedEvents").isArray())
                .andExpect(jsonPath("$.allowedEvents[0]").value("PAY"));
    }

    @Test
    @DisplayName("终态之后不再接受任何事件")
    void terminalStateRejectsFurtherEvents() throws Exception {
        String orderId = createOrder();
        sendEvent(orderId, "PAY");
        sendEvent(orderId, "SHIP");
        sendEvent(orderId, "DELIVER");
        sendEvent(orderId, "COMPLETE");

        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"CANCEL\"}"))
                .andExpect(status().isConflict());
    }

    private String createOrder() throws Exception {
        String orderNo = "NO-T-" + UUID.randomUUID();
        MvcResult result = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\": \"" + orderNo + "\", \"createdBy\": \"alice\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        return body.split("\"orderId\":\"")[1].split("\"")[0];
    }

    private void sendEvent(String orderId, String event) throws Exception {
        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"" + event + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("查询订单：返回状态码与中文描述")
    void getOrderReturnsStatusDescription() throws Exception {
        String orderId = createOrder();

        mockMvc.perform(get("/api/orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.statusDescription").value("已创建"));
    }

    @Test
    @DisplayName("状态是持久的：支付过的订单再次支付必须被拒，而不是从 CREATED 重放")
    void stateSurvivesAcrossRequests() throws Exception {
        String orderId = createOrder();
        sendEvent(orderId, "PAY");

        // 每个请求都会重新 acquire 状态机；若 restore 是空实现，这里会退回 CREATED 并再次接受 PAY
        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"PAY\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/orders/{id}", orderId))
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @DisplayName("可执行事件列表由转移表推导：PAID 之后只剩 SHIP/REFUND（已付款不给取消出口）")
    void allowedEventsFollowTransitionTable() throws Exception {
        String orderId = createOrder();
        sendEvent(orderId, "PAY");

        mockMvc.perform(get("/api/orders/{id}/events", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].event",
                        org.hamcrest.Matchers.containsInAnyOrder("SHIP", "REFUND")));
    }

    @Test
    @DisplayName("已付款订单不能取消：409，且 allowedEvents 里没有 CANCEL")
    void paidOrderCannotBeCancelled() throws Exception {
        String orderId = createOrder();
        sendEvent(orderId, "PAY");

        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"CANCEL\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.currentStatus").value("PAID"))
                .andExpect(jsonPath("$.allowedEvents",
                        org.hamcrest.Matchers.containsInAnyOrder("SHIP", "REFUND")));

        mockMvc.perform(get("/api/orders/{id}", orderId))
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @DisplayName("未知事件返回 400，而不是 500 或静默忽略")
    void unknownEventIsBadRequest() throws Exception {
        String orderId = createOrder();

        mockMvc.perform(post("/api/orders/{id}/events", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\": \"TELEPORT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    @DisplayName("缺 orderNo 返回 400 且指明字段，不再依赖客户端传 orderId")
    void createWithoutOrderNoIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"createdBy\": \"alice\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.orderNo").exists());
    }
}