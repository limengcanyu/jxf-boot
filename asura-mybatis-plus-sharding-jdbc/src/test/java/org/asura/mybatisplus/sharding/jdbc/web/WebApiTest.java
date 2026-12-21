package org.asura.mybatisplus.sharding.jdbc.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.exception.ConflictException;
import org.asura.mybatisplus.sharding.jdbc.exception.ResourceNotFoundException;
import org.asura.mybatisplus.sharding.jdbc.service.OrderService;
import org.asura.mybatisplus.sharding.jdbc.service.ShardInspectionService;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 控制器契约：状态码、problem+json、字段校验、Location 头。
 *
 * <p>不启动 Spring 上下文里的真实分片组件——路由与落点由 {@code *IT} 用真实 MySQL 验证。
 */
@WebMvcTest(controllers = OrderController.class)
@AutoConfigureMockMvc(addFilters = false)
class WebApiTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    OrderService orderService;

    @MockitoBean
    ShardInspectionService shardInspectionService;

    @Test
    void createReturns201AndLocation() throws Exception {
        when(orderService.place(any())).thenReturn(order(123L, OrderStatus.CREATED));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"SO-1\",\"userId\":1,\"amount\":12.34}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/123"))
                .andExpect(jsonPath("$.id").value(123))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    void createRejectsInvalidBodyWithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"\",\"userId\":0,\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.orderNo").exists())
                .andExpect(jsonPath("$.errors.userId").exists())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void createMapsConflictTo409() throws Exception {
        when(orderService.place(any())).thenThrow(new ConflictException("订单号已存在：SO-1"));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"SO-1\",\"userId\":1,\"amount\":1.00}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void getReturnsPersistedOrder() throws Exception {
        when(orderService.require(9L)).thenReturn(order(9L, OrderStatus.PAID));

        mockMvc.perform(get("/api/orders/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void getMapsMissingOrderTo404() throws Exception {
        when(orderService.require(anyLong())).thenThrow(ResourceNotFoundException.of("订单", 9L));

        mockMvc.perform(get("/api/orders/9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("订单不存在：9"))
                .andExpect(jsonPath("$.instance").value("/api/orders/9"));
    }

    @Test
    void getMapsIllegalArgumentTo400() throws Exception {
        when(orderService.require(anyLong())).thenThrow(new IllegalArgumentException("非法主键"));

        mockMvc.perform(get("/api/orders/-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("非法主键"));
    }

    @Test
    void unexpectedFailureIsWrappedAs500WithoutLeakingTheMessage() throws Exception {
        when(orderService.count()).thenThrow(new IllegalStateException("数据库挂了"));

        mockMvc.perform(get("/api/orders/count"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title").value("服务器内部错误"))
                // 陌生异常的消息不对外，避免把 SQL / 类名泄露出去
                .andExpect(jsonPath("$.detail").value("请稍后重试"));
    }

    @Test
    void listsOrdersOfOneShard() throws Exception {
        when(orderService.listByUser(1L)).thenReturn(List.of(order(1L, OrderStatus.CREATED)));

        mockMvc.perform(get("/api/orders").param("userId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].orderNo").value("SO-1"));
    }

    @Test
    void missingUserIdIsClientErrorNotServerError() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("userId")));
    }

    @Test
    void nonNumericUserIdIsClientError() throws Exception {
        mockMvc.perform(get("/api/orders").param("userId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("userId")));
    }

    @Test
    void malformedJsonIsClientError() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void wrongMethodIs405AndKeepsTheProblemBody() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    void pageCarriesMergedTotalAndPages() throws Exception {
        when(orderService.page(1, 2)).thenReturn(new PageResult<>(List.of(order(1L, OrderStatus.CREATED)), 5, 1, 2));

        mockMvc.perform(get("/api/orders/page").param("current", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.pages").value(3));
    }

    @Test
    void shardsExposeFourPhysicalTables() throws Exception {
        when(shardInspectionService.distribution()).thenReturn(List.of(
                new ShardTableStat("ds_0", "t_order_0", 1L),
                new ShardTableStat("ds_0", "t_order_1", 2L),
                new ShardTableStat("ds_1", "t_order_0", 3L),
                new ShardTableStat("ds_1", "t_order_1", 4L)));

        mockMvc.perform(get("/api/orders/shards"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tables.length()").value(4))
                .andExpect(jsonPath("$.tables[3].rows").value(4));
    }

    @Test
    void countReturnsPlainNumber() throws Exception {
        when(orderService.count()).thenReturn(7L);

        mockMvc.perform(get("/api/orders/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("7"));
    }

    @Test
    void cancelReturnsCancelledOrder() throws Exception {
        when(orderService.cancel(5L)).thenReturn(order(5L, OrderStatus.CANCELLED));

        mockMvc.perform(post("/api/orders/5/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    private static Order order(Long id, OrderStatus status) {
        return new Order(id, "SO-1", 1L, new BigDecimal("1.00"), status, Instant.EPOCH);
    }
}