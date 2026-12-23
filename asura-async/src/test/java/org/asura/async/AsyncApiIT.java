package org.asura.async;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层：租户头是否透传到工作线程、异步受理是否返回 202。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AsyncApiIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("请求头里的租户会被带进每个异步任务的工作线程")
    void tenantHeaderReachesWorkers() throws Exception {
        mockMvc.perform(get("/api/orders/{orderNo}/overview", "SO-100")
                        .header("X-Tenant-Id", "tenant-abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customer.tenant").value("tenant-abc"))
                .andExpect(jsonPath("$.stock.tenant").value("tenant-abc"))
                .andExpect(jsonPath("$.shipping.tenant").value("tenant-abc"))
                .andExpect(jsonPath("$.customer.workerThread").value(org.hamcrest.Matchers.startsWith("asura-async-")));
    }

    @Test
    @DisplayName("没有租户头时用 public 兜底，不出现 null 泄漏给下游")
    void defaultTenantWhenHeaderMissing() throws Exception {
        mockMvc.perform(get("/api/orders/{orderNo}/overview", "SO-101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock.tenant").value("public"));
    }

    @Test
    @DisplayName("核心下游挂了回 502 中文信封，不是 500——别让依赖故障看起来像我们的代码缺陷")
    void coreDownstreamFailureIsBadGateway() throws Exception {
        mockMvc.perform(get("/api/orders/{orderNo}/overview", "SO-FAIL")
                        .header("X-Tenant-Id", "tenant-abc"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.title").value("下游调用失败"))
                .andExpect(jsonPath("$.detail").value("依赖服务暂时不可用，请稍后重试"));
    }

    @Test
    @DisplayName("异步审计立刻返回 202，不等落库")
    void auditReturnsAccepted() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/audit", "SO-102")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"客户投诉复核","operator":"ops-1"}""")
                        .header("X-Tenant-Id", "tenant-x"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderNo").value("SO-102"))
                .andExpect(jsonPath("$.acceptedAt").isNotEmpty());
    }

    @Test
    @DisplayName("审计原因缺失时返回 400 并指出字段")
    void auditWithoutReasonIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/audit", "SO-103")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"  "}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.containsString("reason")));
    }

    @Test
    @DisplayName("请求体不是合法 JSON 时返回 400，而不是 500")
    void malformedBodyIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders/{orderNo}/audit", "SO-104")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"));
    }

    @Test
    @DisplayName("框架 4xx 也走中文信封：404 / 405 / 415 / 406")
    void frameworkErrorsAreChinese() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/orders/{orderNo}/overview", "SO-105"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value("请求方法不支持：PUT"));

        mockMvc.perform(post("/api/orders/{orderNo}/audit", "SO-106")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("Content-Type 不支持"));

        mockMvc.perform(get("/api/orders/{orderNo}/overview", "SO-107")
                        .accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.title").value("无法满足 Accept"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("application/json")));
    }
}
