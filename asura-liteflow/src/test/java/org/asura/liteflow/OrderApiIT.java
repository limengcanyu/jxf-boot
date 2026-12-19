package org.asura.liteflow;

import org.asura.liteflow.persist.InMemoryStockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层：只测状态码、错误体字段和对外契约，业务分支留在 {@link OrderFlowIT}。
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderApiIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryStockRepository stockRepository;

    @BeforeEach
    void resetStock() {
        stockRepository.reset();
    }

    @Test
    @DisplayName("下单成功：返回金额三元组与执行轨迹")
    void placeOrderReturnsAmountsAndTrace() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-1","quantity":2,"couponCode":"SAVE50"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").isNotEmpty())
                .andExpect(jsonPath("$.originalAmount").value(200.00))
                .andExpect(jsonPath("$.payableAmount").value(200.00))
                .andExpect(jsonPath("$.executedNodes").isArray())
                .andExpect(jsonPath("$.executedNodes[0]").value("validate"));
    }

    @Test
    @DisplayName("库存不足：409，并带上可用数量")
    void insufficientStockIsConflict() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-3","quantity":1}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("库存不足"))
                .andExpect(jsonPath("$.available").value(0));
    }

    @Test
    @DisplayName("支付被拒：409，并说明限额")
    void paymentRejectedIsConflict() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-2","quantity":2}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("支付被拒"))
                .andExpect(jsonPath("$.singleLimit").value(5000));
    }

    @Test
    @DisplayName("缺 quantity：400，错误指向具体字段（不是'请求体无法解析'）")
    void missingQuantityIsFieldError() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.quantity").exists());
    }

    @Test
    @DisplayName("坏 JSON：400，且不把堆栈洗成 500")
    void malformedJsonIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"));
    }
}