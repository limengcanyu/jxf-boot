package org.asura.guava;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 端到端：真切面 + 真异常处理器。
 *
 * <p>单元测试分别验证了"切面会抛"和"处理器会转 429"，但两者之间还有一层没被验证：
 * 切面抛的异常能不能被 {@code @RestControllerAdvice} 接住。切面是 Spring AOP 代理，
 * 异常从代理里冒出来时如果带了别的包装（或被吞掉），HTTP 层表现就不再是 429。</p>
 *
 * <p>断言方式刻意做成"连着打几次，最后一次必须 429"：限流器是时间相关的，
 * 只打两次在慢机器上可能都拿到令牌（两次调用间隔超过令牌再生周期）。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class GuavaLimitFlowIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("注解接口打满后返回 429 + Retry-After，格式是统一 JSON")
    void annotatedEndpointReturnsTooManyRequests() throws Exception {
        MvcResult last = null;
        for (int i = 0; i < 8; i++) {
            last = mockMvc.perform(get("/limit/custom-msg")).andReturn();
            if (last.getResponse().getStatus() == 429) {
                break;
            }
            assertThat(last.getResponse().getStatus()).isEqualTo(200);
        }

        assertThat(last.getResponse().getStatus()).isEqualTo(429);
        assertThat(last.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(last.getResponse().getContentType()).contains(MediaType.APPLICATION_JSON_VALUE);
        assertThat(last.getResponse().getContentAsString())
                .contains("\"code\":429")
                .contains("系统繁忙，请稍后再试！");
    }

    @Test
    @DisplayName("手写限流接口永远 200，降级走响应体文案而不是错误码")
    void manualEndpointAlwaysReturns200() throws Exception {
        for (int i = 0; i < 6; i++) {
            MvcResult result = mockMvc.perform(get("/limit/manual")).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            assertThat(result.getResponse().getContentAsString()).isIn("请求成功", "当前排队人数较多，请稍后再试！");
        }
    }
}