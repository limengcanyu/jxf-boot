package org.asura.guava;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 错误信封的契约测试：所有错误出口必须是同一套 problem+json，且不泄漏内部细节。
 *
 * <p>为什么用裸 {@link HttpClient}：{@code TestRestTemplate}/{@code RestClient} 会"帮我们"处理一些
 * 状态码与内容协商（连 406 都能在客户端消化掉），而这里要验的正是服务端在协商失败、方法不支持、
 * 路径不存在时到底吐了什么。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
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
        HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/limit/annotated"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(405, response.statusCode());
        assertEquals(PROBLEM_JSON, contentType(response));
        assertEquals("GET", response.headers().firstValue("Allow").orElse(null));
        assertTrue(response.body().contains("该接口只支持 GET，收到 POST"), response.body());
        assertNoInternals(response.body());
    }

    @Test
    @Order(3)
    void unacceptableAcceptGets406NotASneaky200() throws Exception {
        // 端点只产出 text/plain（String 返回值）。原来 Accept: application/xml 会拿到
        // 200 + Content-Type: application/xml + "请求成功"：声明与内容不符。
        HttpResponse<String> rejected = get("/limit/manual", "application/xml");

        assertEquals(406, rejected.statusCode(), "body=" + rejected.body());
        assertEquals(PROBLEM_JSON, contentType(rejected));
        assertTrue(rejected.body().contains("\"title\":\"响应类型不可接受\""), rejected.body());
        assertFalse(rejected.body().isBlank(), "406 不能是空 body：调用方拿不到任何可读信息");
        assertNoInternals(rejected.body());

        // 收窄字符串转换器不能误伤普通调用：不带 Accept 头依旧是 200 + text/plain
        HttpResponse<String> plain = get("/limit/manual", null);
        assertEquals(200, plain.statusCode());
        assertEquals("text/plain", contentType(plain));
    }

    @Test
    @Order(4)
    void bothLimiterPathsRejectWithTheSame429Envelope() throws Exception {
        // 注解链路（1 个/秒）与手写链路（2 个/秒）必须给出同一个信封：
        // 原来手写链路被拒时 return 200 + "当前排队人数较多，请稍后再试！"，两条链路语义相反
        HttpResponse<String> annotated = firstRejection("/limit/custom-msg", 12);
        assertNotNull(annotated, "注解链路连打 12 次都没被限流");
        assertEnvelope(annotated);

        HttpResponse<String> manual = concurrentRejection("/limit/manual", 20);
        assertNotNull(manual, "手写链路连打 30 次都没被限流：2 个/秒的桶不可能放行这么多");
        assertEnvelope(manual);
    }

    private void assertEnvelope(HttpResponse<String> limited) {
        assertEquals(429, limited.statusCode());
        assertEquals(PROBLEM_JSON, contentType(limited));
        assertEquals("1", limited.headers().firstValue("Retry-After").orElse(null),
                "429 必须带 Retry-After 头，标准客户端读的是头");
        assertTrue(limited.body().contains("\"title\":\"请求被限流\""), limited.body());
        assertTrue(limited.body().contains("\"retryAfterSeconds\":1"), limited.body());
        assertNoInternals(limited.body());
    }

    /**
     * 并发打才有意义：{@code tryAcquire(500ms)} 会阻塞等令牌，串行请求的等待时间恰好等于令牌再生周期，
     * 单线程连打多少次都不会被拒（第一版正是这么写的，把缺陷复现成了"通过"）。
     */
    private HttpResponse<String> concurrentRejection(String path, int concurrency) throws Exception {
        List<CompletableFuture<HttpResponse<String>>> futures = new ArrayList<>();
        for (int i = 0; i < concurrency; i++) {
            futures.add(client.sendAsync(HttpRequest.newBuilder(URI.create(base() + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        HttpResponse<String> rejected = null;
        for (CompletableFuture<HttpResponse<String>> future : futures) {
            HttpResponse<String> response = future.get();
            assertTrue(response.statusCode() == 200 || response.statusCode() == 429,
                    "只应有 200/429，实际 " + response.statusCode());
            if (response.statusCode() == 429 && rejected == null) {
                rejected = response;
            }
        }
        return rejected;
    }

    private HttpResponse<String> firstRejection(String path, int attempts) throws Exception {
        for (int i = 0; i < attempts; i++) {
            HttpResponse<String> response = get(path, null);
            if (response.statusCode() == 429) {
                return response;
            }
        }
        return null;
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