package org.asura.guava;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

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
    @DisplayName("注解接口打满后返回 429 + Retry-After，格式是统一 problem+json")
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
        assertThat(last.getResponse().getContentType()).contains("application/problem+json");
        assertThat(last.getResponse().getContentAsString())
                .contains("\"title\":\"请求被限流\"")
                .contains("系统繁忙，请稍后再试！");
    }

    @Test
    @DisplayName("手写限流接口被拒时也是 429，不能是 200 + 友好文案")
    void manualEndpointRejectsWithTooManyRequests() throws Exception {
        // 这条断言原来是"手写限流接口永远 200，降级走响应体文案"——那正是缺陷本身：
        // 同一个模块里注解链路 429、手写链路 200，调用方无法用一套逻辑处理"被限流"。
        //
        // 必须并发打：串行时 tryAcquire 会阻塞等下一个令牌（500ms 的等待恰好等于 2/s 的再生周期），
        // 单线程连打 20 次也全都是 200——第一版就是这么写的，测试自己先把缺陷复现成了"通过"。
        int concurrency = 20;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        MvcResult rejected;
        try {
            List<Callable<MvcResult>> tasks = IntStream.range(0, concurrency)
                    .mapToObj(i -> (Callable<MvcResult>) () -> mockMvc.perform(get("/limit/manual")).andReturn())
                    .toList();
            List<Future<MvcResult>> futures = pool.invokeAll(tasks);
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get());
            }
            for (MvcResult result : results) {
                assertThat(result.getResponse().getStatus()).isIn(200, 429);
                if (result.getResponse().getStatus() == 200) {
                    assertThat(result.getResponse().getContentAsString()).isEqualTo("请求成功");
                }
            }
            rejected = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 429)
                    .findFirst().orElse(null);
        } finally {
            pool.shutdownNow();
        }

        assertThat(rejected).as("连打 20 次都没被限流：2 个/秒的桶不可能放行这么多").isNotNull();
        assertThat(rejected.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(rejected.getResponse().getContentType()).contains("application/problem+json");
        assertThat(rejected.getResponse().getContentAsString()).contains("当前排队人数较多，请稍后再试！");
    }
}