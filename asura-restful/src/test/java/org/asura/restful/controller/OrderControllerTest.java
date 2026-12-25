package org.asura.restful.controller;

import org.asura.restful.dto.request.OrderCreateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单接口（MockMvc）。
 *
 * <p>和 {@link UserControllerTest} 一样去掉了 {@code @TestMethodOrder} + {@code static} 字段：
 * 每条用例在 {@code @BeforeEach} 里自建一单，互不依赖。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String orderId;

    @BeforeEach
    void setUp() throws Exception {
        MvcResult result = mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(OrderCreateRequest.builder()
                                .userId("user-123")
                                .totalAmount(new BigDecimal("99.99"))
                                .remark("测试订单")
                                .build())))
                .andExpect(status().isCreated())
                .andReturn();

        orderId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("id").asText();
    }

    @Test
    @DisplayName("创建订单：201、初始待支付、订单号带日期")
    void createOrder() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"user-1\",\"totalAmount\":1.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(201))
                .andExpect(jsonPath("$.data.status").value(0))
                .andExpect(jsonPath("$.data.statusDesc").value("待支付"))
                .andExpect(jsonPath("$.data.orderNo").value(matchesPattern("ORD\\d{14}")));
    }

    @Test
    @DisplayName("订单号不重复（原来用毫秒时间戳 + new Random 会撞号）")
    void orderNoIsUnique() throws Exception {
        Set<String> orderNos = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            MvcResult result = mockMvc.perform(post("/orders")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"userId\":\"u\",\"totalAmount\":1.00}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            orderNos.add(objectMapper.readTree(result.getResponse().getContentAsString())
                    .get("data").get("orderNo").asText());
        }
        assertThat(orderNos).hasSize(20);
    }

    @Test
    @DisplayName("金额小于 0.01 被拒")
    void createOrderWithInvalidAmount() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"u\",\"totalAmount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.totalAmount").value("订单金额必须大于0"));
    }

    @Test
    @DisplayName("备注超过 200 字被拒（原来没有上限）")
    void createOrderWithTooLongRemark() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"u\",\"totalAmount\":1.00,\"remark\":\"" + "x".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.remark").value("备注不能超过200字"));
    }

    @Test
    @DisplayName("查询单个订单")
    void getOrderById() throws Exception {
        mockMvc.perform(get("/orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(orderId))
                .andExpect(jsonPath("$.data.orderNo").exists());
    }

    @Test
    @DisplayName("分页：页码超范围返回空列表")
    void listOrdersWithPageOutOfRange() throws Exception {
        mockMvc.perform(get("/orders").param("page", "999").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data").isEmpty());
    }

    @Test
    @DisplayName("分页：size 上限 100，超过被拒")
    void listOrdersWithTooLargeSize() throws Exception {
        mockMvc.perform(get("/orders").param("page", "1").param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("更新状态：0→1，状态描述跟着变")
    void updateOrderStatus() throws Exception {
        mockMvc.perform(patch("/orders/{id}/status", orderId).param("status", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(1))
                .andExpect(jsonPath("$.data.statusDesc").value("已支付"));
    }

    @Test
    @DisplayName("更新状态：非法状态码被拒")
    void updateOrderStatusWithInvalidStatus() throws Exception {
        mockMvc.perform(patch("/orders/{id}/status", orderId).param("status", "7"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("无效的订单状态"));
    }

    @Test
    @DisplayName("删除订单：HTTP 200 且响应体 code 与状态码一致")
    void deleteOrder() throws Exception {
        // 整改前：HTTP 200 但 body 里 code=204
        mockMvc.perform(delete("/orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(nullValue()));
        // 200 不等于真删了：再查一次必须 404，否则删接口退化成空壳也没人发现
        mockMvc.perform(get("/orders/{id}", orderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("查询不存在的订单返回 404")
    void getOrderByIdNotFound() throws Exception {
        mockMvc.perform(get("/orders/{id}", "nonexistent-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("金额超过 2 位小数被拒：9.999 不能当成 9.999 元存下来")
    void rejectsAmountWithTooManyDecimals() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(OrderCreateRequest.builder()
                                .userId("user-123")
                                .totalAmount(new BigDecimal("9.999"))
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.totalAmount").value("订单金额最多 12 位整数、2 位小数"));

        // 21 位整数同样超出 DECIMAL(14,2)
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(OrderCreateRequest.builder()
                                .userId("user-123")
                                .totalAmount(new BigDecimal("999999999999999999999"))
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.totalAmount").value("订单金额最多 12 位整数、2 位小数"));
    }

    @Test
    @DisplayName("sortDir 大小写都接受：ASC 不再被 400 拦下（service 层本来就 equalsIgnoreCase）")
    void acceptsUpperCaseSortDirection() throws Exception {
        mockMvc.perform(get("/orders").param("sortDir", "ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 非 asc/desc：400，且错误消息用的是注解上写的 message（原来冒出来的是正则原文）
        String body = mockMvc.perform(get("/orders").param("sortDir", "sideways"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("排序方向只能是 asc 或 desc");
    }
}
