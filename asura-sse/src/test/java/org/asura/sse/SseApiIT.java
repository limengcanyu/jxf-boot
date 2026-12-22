package org.asura.sse;

import org.asura.sse.service.OrderEventService;
import org.asura.sse.connection.ConnectionRegistry;
import org.asura.sse.connection.EventReplayBuffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层契约。SSE 连接本身由 {@link SseStreamIT} 用真连接测，这里只测普通 JSON 端点与错误码。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SseApiIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConnectionRegistry registry;

    @Autowired
    private EventReplayBuffer replayBuffer;

    @Autowired
    private OrderEventService orderEventService;

    @BeforeEach
    void setUp() {
        registry.clear();
        replayBuffer.clear();
        orderEventService.reset();
    }

    @Test
    @DisplayName("统计接口给出连接数、事件序号与心跳轮次")
    void statsAreExposed() throws Exception {
        mockMvc.perform(get("/api/events/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connections").value(0))
                .andExpect(jsonPath("$.events").value(0))
                .andExpect(jsonPath("$.buffered").value(0));
    }

    @Test
    @DisplayName("订单列表与详情")
    void ordersAreQueryable() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].orderNo").value("ORD-1"))
                .andExpect(jsonPath("$[0].status").value("CREATED"));

        mockMvc.perform(get("/api/orders/{orderNo}", "ORD-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @DisplayName("改状态带的备注落地：随后查询能查到，且 updatedAt 不再随请求时间漂移")
    void statusChangeIsPersistedWithRemarkAndTime() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/status", "ORD-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHIPPED\",\"remark\":\"顺丰已揽收\"}"))
                .andExpect(status().isOk());

        String first = mockMvc.perform(get("/api/orders/{orderNo}", "ORD-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remark").value("顺丰已揽收"))
                .andReturn().getResponse().getContentAsString();

        Thread.sleep(50);
        String second = mockMvc.perform(get("/api/orders/{orderNo}", "ORD-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remark").value("顺丰已揽收"))
                .andReturn().getResponse().getContentAsString();

        String firstTime = first.replaceAll(".*\"updatedAt\":\"([^\"]+)\".*", "$1");
        String secondTime = second.replaceAll(".*\"updatedAt\":\"([^\"]+)\".*", "$1");
        org.assertj.core.api.Assertions.assertThat(secondTime)
                .as("没有任何新变更，两次查询的 updatedAt 必须一样：%s vs %s", firstTime, secondTime)
                .isEqualTo(firstTime);
    }

    @Test
    @DisplayName("不存在的订单返回 404")
    void unknownOrderReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/orders/{orderNo}", "ORD-X"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("订单不存在"));
    }

    @Test
    @DisplayName("改状态返回事件 id 与送达数；无人订阅时 delivered=0 但事件已进缓冲")
    void updateStatusWithoutSubscriberStillBuffersEvent() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/status", "ORD-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PAID","remark":"线下已付"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value("ORD-1"))
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.eventId").value(1))
                .andExpect(jsonPath("$.delivered").value(0));

        // 事件没有被丢弃：晚连上来的客户端可以靠 Last-Event-ID 补到
        mockMvc.perform(get("/api/events/stats"))
                .andExpect(jsonPath("$.events").value(1))
                .andExpect(jsonPath("$.buffered").value(1));
    }

    @Test
    @DisplayName("枚举写错返回 400，并且指出是请求体问题，不是 500")
    void invalidStatusValueIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/status", "ORD-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"SHIPPING"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"));
    }

    @Test
    @DisplayName("缺 status 字段返回 400，并指出字段名")
    void missingStatusIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/status", "ORD-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"remark":"没状态"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.containsString("status")));
    }

    @Test
    @DisplayName("给不在线的客户端发订阅请求返回 404，而不是静默成功")
    void subscribeFromUnknownClientReturnsNotFound() throws Exception {
        mockMvc.perform(post("/api/events/{clientId}/subscribe", "ghost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"channel":"orders"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("客户端不在线"));
    }

    @Test
    @DisplayName("框架自己的 4xx 也是中文信封：路径不存在 404、方法不支持 405、Content-Type 不支持 415")
    void frameworkClientErrorsUseTheSameChineseEnvelope() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/events/stats"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"));

        mockMvc.perform(post("/api/orders/{orderNo}/status", "ORD-1")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("请求内容类型不支持"));
    }

    @Test
    @DisplayName("跨域对整个 /api/** 生效：订单接口也要回 Access-Control-Allow-Origin")
    void corsCoversOrderEndpointsNotOnlyStream() throws Exception {
        // 只映射 /api/events/** 时：跨域页面能收到推送，但点"改状态"按钮直接被浏览器拦
        mockMvc.perform(get("/api/orders").header("Origin", "https://app.example"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "*"));

        mockMvc.perform(post("/api/orders/ORD-1/status")
                        .header("Origin", "https://app.example")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "*"));

        mockMvc.perform(get("/api/events/stats").header("Origin", "https://app.example"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "*"));
    }

    @Test
    @DisplayName("断开离线客户端返回 closed=0，幂等且不报错")
    void disconnectUnknownClientIsIdempotent() throws Exception {
        mockMvc.perform(delete("/api/events/{clientId}", "ghost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value("ghost"))
                .andExpect(jsonPath("$.closed").value(0));
    }
}