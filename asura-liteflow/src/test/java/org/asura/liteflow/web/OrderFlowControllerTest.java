package org.asura.liteflow.web;

import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.service.OrderFlowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderFlowControllerTest {

    private OrderFlowService orderFlowService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        orderFlowService = mock(OrderFlowService.class);
        mvc = MockMvcBuilders.standaloneSetup(new OrderFlowController(orderFlowService)).build();
    }

    @Test
    @DisplayName("下单成功返回 200 与金额明细；vip 省略按 false 传下去")
    void placeReturnsView() throws Exception {
        when(orderFlowService.place(eq("SKU-1"), eq(2), eq(false), eq(null)))
                .thenReturn(new PlaceOrderResult("SO-1", "SKU-1", "机械键盘", 2,
                        new BigDecimal("200.00"), new BigDecimal("20.00"), new BigDecimal("180.00"),
                        List.of("validate", "price", "notify", "audit"), List.of("notify"), 9L));

        mvc.perform(post("/api/orders/place")
                        .contentType("application/json")
                        .content("""
                                {"skuId":"SKU-1","quantity":2}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value("SO-1"))
                .andExpect(jsonPath("$.skuName").value("机械键盘"))
                .andExpect(jsonPath("$.payableAmount").value(180.00))
                .andExpect(jsonPath("$.executedNodes[0]").value("validate"))
                .andExpect(jsonPath("$.bypassFailures[0]").value("notify"));

        verify(orderFlowService).place("SKU-1", 2, false, null);
    }

    @Test
    @DisplayName("vip=true 与券码一起传下去，不能丢字段")
    void passesVipAndCoupon() throws Exception {
        when(orderFlowService.place(anyString(), anyInt(), anyBoolean(), anyString()))
                .thenReturn(new PlaceOrderResult("SO-2", "SKU-2", "显示器", 1,
                        new BigDecimal("3999.00"), new BigDecimal("399.90"), new BigDecimal("3599.10"),
                        List.of("vipDiscount"), List.of(), 5L));

        mvc.perform(post("/api/orders/place")
                        .contentType("application/json")
                        .content("""
                                {"skuId":"SKU-2","quantity":1,"vip":true,"couponCode":"SAVE50"}
                                """))
                .andExpect(status().isOk());

        verify(orderFlowService).place("SKU-2", 1, true, "SAVE50");
    }

    @Test
    @DisplayName("库存不足由控制器抛出，交给 @RestControllerAdvice 转 409（这里只验传递）")
    void insufficientStockPropagates() {
        when(orderFlowService.place(anyString(), anyInt(), anyBoolean(), eq(null)))
                .thenThrow(new InsufficientStockException("SKU-3", 1, 0));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mvc.perform(post("/api/orders/place")
                        .contentType("application/json")
                        .content("""
                                {"skuId":"SKU-3","quantity":1}
                                """)))
                .hasCauseInstanceOf(InsufficientStockException.class);
    }
}
