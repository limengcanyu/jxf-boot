package org.asura.resilience4j;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 错误信封的契约测试：所有错误出口必须是同一套 problem+json，且不泄漏内部细节。
 *
 * <p>为什么用裸 {@link HttpClient} 而不是 {@code TestRestTemplate}：客户端会"帮我们"处理一些状态码
 * （{@code RestClient} 连 406 都会在客户端消化掉），而这里要验的正是服务端在协商失败、方法不支持、
 * 路径不存在时到底吐了什么。{@code TestRestTemplate} 还会把 body 反序列化成对象，丢掉问题。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.active=resilience4j")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HttpEnvelopeIT {

    private static final String PROBLEM_JSON = "application/problem+json";

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    @Order(1)
    void unknownPathIsAProblemJsonWithChineseTitle() throws Exception {
        HttpResponse<String> response = get("/api/nope", null);

        assertEquals(404, response.statusCode());
        assertEquals(PROBLEM_JSON, contentType(response));
        assertTrue(response.body().contains("\"title\":\"资源不存在\""), response.body());
        assertTrue(response.body().contains("\"instance\":\"/api/nope\""), response.body());
        assertNoInternals(response.body());
    }

    @Test
    @Order(2)
    void wrongMethodExplainsWhatIsSupported() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/ratelimiter/limiter1"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(405, response.statusCode());
        assertEquals(PROBLEM_JSON, contentType(response));
        assertEquals("GET", response.headers().firstValue("Allow").orElse(null));
        assertTrue(response.body().contains("该接口只支持 GET，收到 POST"), response.body());
        assertTrue(response.body().contains("\"title\":\"请求方法不支持\""), response.body());
        assertNoInternals(response.body());
    }

    @Test
    @Order(3)
    void unacceptableAcceptGets406NotAnEmptyBody() throws Exception {
        // 端点只产出 text/plain（String 返回值），客户端却只要 xml → 必须在服务端显式回 406。
        // 用 /hello/{name}（没有限流）而不是 limiter 端点，否则可能先撞上 429 而不是 406。
        HttpResponse<String> response = get("/hello/rock", "application/xml");

        assertEquals(406, response.statusCode(), "body=" + response.body());
        assertEquals(PROBLEM_JSON, contentType(response));
        assertTrue(response.body().contains("\"title\":\"响应类型不可接受\""), response.body());
        assertFalse(response.body().isBlank(), "406 不能是空 body：调用方拿不到任何可读信息");
        assertNoInternals(response.body());

        // 收窄字符串转换器的媒体类型不能误伤普通调用：不带 Accept 头依旧是 200 + text/plain
        HttpResponse<String> plain = get("/hello/rock", null);
        assertEquals(200, plain.statusCode());
        assertEquals("text/plain", contentType(plain));
    }

    @Test
    @Order(4)
    void rateLimiterRejectionIs429WithRetryAfter() throws Exception {
        HttpResponse<String> limited = null;
        for (int i = 0; i < 10 && limited == null; i++) {
            HttpResponse<String> response = get("/ratelimiter/limiter1", null);
            if (response.statusCode() == 429) {
                limited = response;
            }
        }

        assertNotNull(limited, "连打 10 次都没被限流：限流器没生效");
        assertEquals(PROBLEM_JSON, contentType(limited));
        assertEquals("1", limited.headers().firstValue("Retry-After").orElse(null),
                "429 必须带 Retry-After 头，标准客户端读的是头");
        assertTrue(limited.body().contains("\"title\":\"请求被限流\""), limited.body());
        assertTrue(limited.body().contains("\"retryAfterSeconds\":1"), limited.body());
        assertNoInternals(limited.body());
    }

    @Test
    @Order(5)
    void circuitOpenIs503Envelope() throws Exception {
        HttpResponse<String> open = null;
        for (int i = 0; i < 10 && open == null; i++) {
            HttpResponse<String> response = get("/circuitbreaker/circuitBreakerNoFallbackMethod", null);
            if (response.statusCode() == 503) {
                open = response;
            }
        }

        assertNotNull(open, "连打 10 次熔断器都没打开：backendA 的 minimumNumberOfCalls 配置没生效");
        assertEquals(PROBLEM_JSON, contentType(open));
        assertTrue(open.body().contains("\"title\":\"依赖服务不可用\""), open.body());
        assertNoInternals(open.body());
    }

    private HttpResponse<String> get(String path, String accept) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base() + path)).GET();
        if (accept != null) {
            builder.header("Accept", accept);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String base() {
        return "http://localhost:" + port;
    }

    private static String contentType(HttpResponse<String> response) {
        return response.headers().firstValue("Content-Type").orElse("").split(";")[0].trim();
    }

    /** 内部细节（堆栈、异常类名、容器 /error 的字段）绝不能出现在面向调用方的响应里。 */
    private static void assertNoInternals(String body) {
        assertFalse(body.contains("org.springframework"), "响应里泄漏了框架类名：" + body);
        assertFalse(body.contains("at java.base"), "响应里泄漏了堆栈：" + body);
        assertFalse(body.contains("\"trace\""), "响应里泄漏了 trace 字段：" + body);
        assertFalse(body.contains("No static resource"), "响应里泄漏了容器内部措辞：" + body);
    }
}