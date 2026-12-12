package org.asura.resilience4j;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 保护策略的 HTTP 语义测试：被拒绝时到底返回什么状态码。
 *
 * <p>这批用例钉住两件事，都是原始代码没做对的地方：
 * <ul>
 *   <li>限流拒绝必须是 <b>429</b>，不能是 500——调用方靠它区分"我太快了"和"服务坏了"；</li>
 *   <li>熔断打开后必须是 <b>503</b>，且打开时机与 {@code backendA} 的配置（3 次调用 / 50%）一致。</li>
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.profiles.active=resilience4j",
                // 主代码示例配置是"3 次/秒"，测试却要连发 5 次请求断言第 4 次被拒——
                // 判据因此依赖"5 次 HTTP 请求在 1 秒内发完"。这个前提在带 JaCoCo 插桩的
                // 2 核 CI runner 上不成立：第 4 次请求到达时窗口已刷新，得到 200，
                // 报 expected 429 but was 200（run 48970363515）。
                // 把限流窗口拉到 10 秒，判据变成"10 秒内超过 3 次"，与机器快慢无关，
                // 断言的语义（超额必须 429 而不是 500）没有放宽。主代码的示例配置不动。
                "resilience4j.ratelimiter.configs.default.limitRefreshPeriod=10s"
        })
@AutoConfigureTestRestTemplate
class ResilienceApiIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void rateLimiterRejectsWithTooManyRequestsInsteadOfInternalError() {
        List<HttpStatus> statuses = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ResponseEntity<String> response =
                    restTemplate.getForEntity("/ratelimiter/limiter1", String.class);
            statuses.add(HttpStatus.valueOf(response.getStatusCode().value()));
        }
        assertEquals(HttpStatus.OK, statuses.get(0), "第 1 次应当通过");
        assertEquals(HttpStatus.OK, statuses.get(2), "backendA 配置为 3 次/秒，第 3 次仍应通过");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statuses.get(3), "第 4 次应被限流为 429，而不是 500");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statuses.get(4));
    }

    @Test
    void circuitBreakerOpensAfterConfiguredThresholdAndReturnsServiceUnavailable() {
        List<HttpStatus> statuses = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ResponseEntity<String> response =
                    restTemplate.getForEntity("/circuitbreaker/circuitBreakerNoFallbackMethod", String.class);
            statuses.add(HttpStatus.valueOf(response.getStatusCode().value()));
        }
        // backendA：slidingWindowSize=5、minimumNumberOfCalls=3、failureRateThreshold=50
        long failures = statuses.stream().filter(s -> s == HttpStatus.INTERNAL_SERVER_ERROR).count();
        long rejected = statuses.stream().filter(s -> s == HttpStatus.SERVICE_UNAVAILABLE).count();
        assertTrue(failures >= 1, "前几次应当真的抛异常（500），实际 " + statuses);
        assertTrue(rejected >= 1, "达到阈值后应当熔断并返回 503，实际 " + statuses);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, statuses.get(statuses.size() - 1),
                "熔断打开后最后一次仍应是 503，说明熔断器保持打开");
    }

    @Test
    void rateLimiterWithFallbackReturnsFallbackBody() {
        // backendC：3 次 / 10 秒，超过后走 fallback 而不是抛异常
        String first = restTemplate.getForObject("/ratelimiter/limiter3", String.class);
        assertEquals("limiter3 result", first);
        restTemplate.getForObject("/ratelimiter/limiter3", String.class);
        restTemplate.getForObject("/ratelimiter/limiter3", String.class);
        String fourth = restTemplate.getForObject("/ratelimiter/limiter3", String.class);
        assertEquals("限流回调结果", fourth, "配置了 fallbackMethod 的端点应返回兜底文案而不是 429");
    }
}
