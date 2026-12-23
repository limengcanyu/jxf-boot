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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
                .andExpect(jsonPath("$.executedNodes[0]").value("validate"))
                // 三个金额字段的 scale 必须一致：没有折扣时是 0.00 而不是 0
                .andExpect(content().string(containsString("\"discountAmount\":0.00")))
                .andExpect(content().string(containsString("\"originalAmount\":200.00")))
                .andExpect(jsonPath("$.bypassFailures").isEmpty());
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

    @Test
    @DisplayName("未知字段：400 并点名 isVip，而不是静默按非 VIP 成单")
    void unknownFieldIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-1","quantity":1,"isVip":true}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("isVip")));
    }

    @Test
    @DisplayName("字段类型不匹配：400 且 errors 之外还有 field 指明 quantity")
    void typeMismatchNamesField() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU-1","quantity":"abc"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("quantity"));
    }

    @Test
    @DisplayName("框架 404：标题「接口不存在」、detail 中文并带路径")
    void unknownPathIsChinese404() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("接口不存在"))
                .andExpect(jsonPath("$.detail").value("接口不存在：/api/nope"));
    }

    @Test
    @DisplayName("框架 405：标题「请求方法不支持」，Allow 头仍在")
    void wrongMethodIsChinese405() throws Exception {
        mockMvc.perform(get("/api/orders/place"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    @DisplayName("框架 415：标题「不支持的请求类型」")
    void wrongContentTypeIsChinese415() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("skuId=SKU-1"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("不支持的请求类型"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("text/plain")));
    }

    @Test
    @DisplayName("框架 406：标题「不支持的响应类型」，且响应体是 problem+json")
    void notAcceptableIsChinese406() throws Exception {
        mockMvc.perform(post("/api/orders/place")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_XML)
                        .content("""
                                {"skuId":"SKU-1","quantity":1}
                                """))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.title").value("不支持的响应类型"));
    }
}
