package org.asura.resilience4j;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.nio.charset.StandardCharsets;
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
class ResilienceApiIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void rateLimiterRejectsWithTooManyRequestsInsteadOfInternalError() {
        List<HttpStatus> statuses = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            statuses.add(statusOf(read(HttpMethod.GET, "/ratelimiter/limiter1")));
        }
        assertEquals(HttpStatus.OK, statuses.get(0), "第 1 次应当通过");
        assertEquals(HttpStatus.OK, statuses.get(2), "backendA 配置为 3 次/秒，第 3 次仍应通过");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statuses.get(3), "第 4 次应被限流为 429，而不是 500");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statuses.get(4));

        // 退避时长必须出现在响应头里：标准客户端、网关、SDK 读的是 Retry-After，
        // 不是 body 里的私有字段。原来只有 body 的 retryAfterSeconds，头是空的。
        EntityExchangeResult<byte[]> limited = read(HttpMethod.GET, "/ratelimiter/limiter1");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statusOf(limited));
        assertEquals("1", limited.getResponseHeaders().getFirst("Retry-After"), "429 必须带 Retry-After 头");
    }

    @Test
    void rateLimitedEndpointRejectsNonGetWithoutSpendingAPermit() {
        // 端点原来是不限方法的 @RequestMapping：HEAD / OPTIONS / POST 都命中方法体、各吃一个令牌，
        // 监控探活会把自己的限流配额吃掉。现在只映射 GET，其它方法在进入方法体前就被 405 拦下。
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, statusOf(read(HttpMethod.POST, "/ratelimiter/limiter1")));
    }

    @Test
    void circuitBreakerFallbackHandlesBusinessFailureNotJustOpenCircuit() {
        // ?fail=true 稳定失败（原来是一枚硬币），fallback 声明的是 Exception，
        // 所以方法体自己抛的异常也会进兜底——不会被兜成 500
        List<HttpStatus> statuses = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            EntityExchangeResult<byte[]> response =
                    read(HttpMethod.GET, "/circuitbreaker/circuitBreakerWithFallbackMethod?fail=true");
            statuses.add(statusOf(response));
            bodies.add(bodyOf(response));
        }
        assertEquals(List.of(HttpStatus.OK, HttpStatus.OK, HttpStatus.OK, HttpStatus.OK, HttpStatus.OK, HttpStatus.OK),
                statuses, "配了 fallback 就该一直有兜底文案，不能有 500");
        assertTrue(bodies.stream().allMatch("熔断结果"::equals), "每次都应返回兜底文案，实际 " + bodies);
    }

    @Test
    void circuitBreakerOpensAfterConfiguredThresholdAndReturnsServiceUnavailable() {
        List<HttpStatus> statuses = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            statuses.add(statusOf(read(HttpMethod.GET, "/circuitbreaker/circuitBreakerNoFallbackMethod")));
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
        String first = bodyOf(read(HttpMethod.GET, "/ratelimiter/limiter3"));
        assertEquals("limiter3 result", first);
        read(HttpMethod.GET, "/ratelimiter/limiter3");
        read(HttpMethod.GET, "/ratelimiter/limiter3");
        String fourth = bodyOf(read(HttpMethod.GET, "/ratelimiter/limiter3"));
        assertEquals("限流回调结果", fourth, "配置了 fallbackMethod 的端点应返回兜底文案而不是 429");
    }

    /**
     * 用字节读、自己转成字符串。
     *
     * <p>不能用 {@code String.class}：错误响应现在是 {@code application/problem+json}，
     * 而本模块把字符串转换器的媒体类型收窄成了 {@code text/plain}（否则会声称"能产出 xml"），
     * 于是客户端在用 String 提取时既可能报 "Error while extracting response"，
     * 也可能协商到 JSON 拿到一个带引号的字符串。这不是服务端缺陷，是测试客户端选错了读取类型。
     */
    private EntityExchangeResult<byte[]> read(HttpMethod method, String path) {
        // Accept 必须显式写：默认会协商到 application/json，String 返回值就变成带引号的
        // JSON 字符串（"limiter3 result"），断言文案永远对不上真实内容。也不加 */*——那又回到 JSON。
        RestTestClient.RequestBodySpec spec = client.method(method).uri(path)
                .accept(MediaType.TEXT_PLAIN, MediaType.APPLICATION_PROBLEM_JSON);
        return spec.exchange().expectBody(byte[].class).returnResult();
    }

    private static HttpStatus statusOf(EntityExchangeResult<byte[]> result) {
        return HttpStatus.valueOf(result.getStatus().value());
    }

    private static String bodyOf(EntityExchangeResult<byte[]> result) {
        byte[] bytes = result.getResponseBody();
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }
}
