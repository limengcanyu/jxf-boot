package org.asura.async;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 总闸：核心下游迟迟不回来时，接口必须自己判失败，而不是一直挂着。
 *
 * <p>这里把 customer 拖到 2 秒、总闸设成 200 毫秒。改之前这条请求会实打实等 2 秒
 * （{@code allOf(...).join()} 没有时间上限），并且返回 200 + 一份迟到的正确数据——
 * 看起来"没问题"，实际已经吃掉一个 Tomcat 线程 2 秒。真实下游没有超时的时候，
 * 这个数字就是 60 秒，并发一上来线程池先满。
 */
@SpringBootTest(properties = {
        "async.downstream.customer-delay=2s",
        "async.downstream.stock-delay=20ms",
        "async.downstream.shipping-delay=20ms",
        "async.downstream.shipping-timeout=1s",
        "async.downstream.overall-timeout=200ms"
})
@AutoConfigureMockMvc
class AsyncOverallTimeoutIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("核心下游超过总闸：504，且不被慢下游拖住")
    void overallTimeoutReturns504Quickly() throws Exception {
        long start = System.currentTimeMillis();

        mockMvc.perform(get("/api/orders/{orderNo}/overview", "SO-TIMEOUT")
                        .header("X-Tenant-Id", "tenant-timeout"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.title").value("下游响应超时"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("SO-TIMEOUT")));

        long costMillis = System.currentTimeMillis() - start;
        assertThat(costMillis)
                .as("总闸 200ms，customer 慢 2s，实际耗时 %dms", costMillis)
                .isLessThan(1_500);
    }
}