package org.asura.rabbitmq.web;

import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.domain.OrderStatus;
import org.asura.rabbitmq.exception.MessagePublishException;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.asura.rabbitmq.service.OrderService;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 契约。这里专测"客户端写错请求"的四种形态：坏 JSON、字段非法、缺必填参数、方法不支持。
 * <p>
 * 只有 {@code Exception} 兜底时它们全变成 500，调用方会以为是服务端故障而重试——
 * 所以这四个用例是回归闸门，任何"顺手加个兜底"的改动都会把它们打红。
 */
@WebMvcTest(OrderController.class)
class OrderControllerWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private ReliablePublisher publisher;

    @Test
    @DisplayName("下单成功：202 已受理，返回订单号与初始状态")
    void createReturnsAccepted() throws Exception {
        when(orderService.create(eq("机械键盘"), eq(2), any()))
                .thenReturn(new Order("o-1", "机械键盘", 2, new BigDecimal("399.00"), OrderStatus.CREATED));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemName":"机械键盘","quantity":2,"amount":399.00}"""))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value("o-1"))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    @DisplayName("字段非法：400，并列出 field: message")
    void invalidFieldIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemName":"","quantity":0,"amount":-1}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("quantity: 数量至少为 1")));

        verify(orderService, never()).create(anyString(), anyInt(), any());
    }

    @Test
    @DisplayName("坏 JSON：400 而不是 500（此前被 Exception 兜底吞成 500）")
    void malformedJsonIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemName\":\"机械键盘\",\"quantity\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"));
    }

    @Test
    @DisplayName("缺必填查询参数：400 而不是 500")
    void missingRequestParameterIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/notices"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"));
    }

    @Test
    @DisplayName("方法不支持：405 而不是 500")
    void unsupportedMethodIsNotAllowed() throws Exception {
        mockMvc.perform(put("/api/orders/o-1"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"));
    }

    @Test
    @DisplayName("订单不存在：404")
    void unknownOrderIsNotFound() throws Exception {
        when(orderService.require("ghost")).thenThrow(new OrderNotFoundException("ghost"));

        mockMvc.perform(get("/api/orders/ghost"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("订单不存在: ghost"));
        verify(orderService).require("ghost");
    }

    @Test
    @DisplayName("广播通知：202，返回 broker 确认的 messageId；消息失败则 503")
    void broadcastReturnsMessageIdOrServiceUnavailable() throws Exception {
        when(publisher.publish(anyString(), anyString(), any())).thenReturn("msg-1");

        mockMvc.perform(post("/api/notices").param("message", "订单已发货"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.messageId").value("msg-1"));

        when(publisher.publish(anyString(), anyString(), any()))
                .thenThrow(new MessagePublishException("broker 拒绝接收消息"));

        mockMvc.perform(post("/api/notices").param("message", "订单已发货"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("消息发送失败"));
    }

    @Test
    @DisplayName("漏写 /api 前缀：404 路径不存在，而不是 500「服务内部错误」")
    void unknownPathIsNotFoundNotServerError() throws Exception {
        mockMvc.perform(get("/orders"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("路径不存在"))
                .andExpect(jsonPath("$.detail").value("路径不存在: /orders"));
    }

    @Test
    @DisplayName("Content-Type 不对：415，而不是 500")
    void wrongContentTypeIsUnsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("Content-Type 不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("text/plain")));
    }

    @Test
    @DisplayName("方法不支持：405 且 detail 是中文、列出支持的方法（不外泄 Spring 英文原话）")
    void wrongMethodIsMethodNotAllowed() throws Exception {
        mockMvc.perform(put("/api/orders"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("PUT")));
    }
    @Test
    @DisplayName("空白广播：400 请求参数不合法，而不是 202 把空消息投进两个队列")
    void blankBroadcastIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/notices").param("message", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"))
                .andExpect(jsonPath("$.detail").value("message: 广播内容不能为空"));

        verify(publisher, never()).publish(anyString(), anyString(), any());
    }

}
