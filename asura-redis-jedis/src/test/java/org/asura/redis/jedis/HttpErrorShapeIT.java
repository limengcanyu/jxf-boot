package org.asura.redis.jedis;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 错误响应的形状测试，跑真端口（{@code RANDOM_PORT}）+ 真 Redis 容器。
 *
 * <p>为什么不能放 {@code RedisControllerTest}（standalone MockMvc）：
 * <ul>
 *   <li>{@code accept-float-as-int=false} 是 Boot 的 {@code spring.jackson.*} 配置，
 *       standalone 根本读不到，{@code 1.9} 在那里仍会被截成 1 并返回 200——<b>同一个请求两种结果</b>；</li>
 *   <li>{@code ProblemDetail} 的自定义属性（{@code field}/{@code rejectedValue}）要靠 Boot 的
 *       {@code ProblemDetailJacksonMixin} 才会平铺成顶层字段，standalone 里拿不到。</li>
 * </ul>
 *
 * <p>HTTP 客户端用 JDK 自带的 {@link HttpClient} 而不是 {@code TestRestTemplate}：
 * Boot 4 拆模块后 {@code org.springframework.boot.test.web.client} 已不在依赖里，
 * 且这里要精确控制 {@code Content-Type}（415 那条）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpErrorShapeIT extends AbstractRedisIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("小数给 ttlSeconds：400 点名字段与收到的值，body 里不能有堆栈")
    void fractionalTtlIsRejectedAndNamed() {
        HttpResponse<String> res = send("POST", "/redis/cache/k",
                "{\"value\":\"v\",\"ttlSeconds\":1.9}", "application/json");

        assertEquals(400, res.statusCode(), res.body());
        String body = res.body();
        assertTrue(body.contains("字段 ttlSeconds 只能是整数，收到小数 1.9"), body);
        assertTrue(body.contains("\"field\":\"ttlSeconds\""), body);
        assertTrue(body.contains("\"rejectedValue\":\"1.9\""), body);
        // 本机 devtools 默认 include-stacktrace=always，不显式配 never 就会把包名、类名、
        // 框架版本一起发给调用方
        assertFalse(body.contains("\"trace\""), body);
        assertFalse(body.contains("tools.jackson"), body);
    }

    @Test
    @DisplayName("ttlSeconds 为 0 或负数：400 拦在 Redis 之前，不是 500 也不是静默永久缓存")
    void nonPositiveTtlIsRejected() {
        for (int ttl : new int[]{0, -5}) {
            HttpResponse<String> res = send("POST", "/redis/cache/k",
                    "{\"value\":\"v\",\"ttlSeconds\":" + ttl + "}", "application/json");

            assertEquals(400, res.statusCode(), "ttl=" + ttl + " body=" + res.body());
            assertTrue(res.body().contains("ttlSeconds 必须是正整数，收到 " + ttl), res.body());
            // 关键：不能出现 Redis 的原始报错，那说明请求已经打到存储层
            assertFalse(res.body().contains("invalid expire time"), res.body());
        }
    }

    @Test
    @DisplayName("查询参数类型不对：400 指出参数名，不是 500")
    void queryParamTypeMismatch() {
        HttpResponse<String> res = send("GET", "/redis/limit/x?limit=abc", null, null);

        assertEquals(400, res.statusCode(), res.body());
        assertTrue(res.body().contains("参数 limit 的值无法解析：abc"), res.body());
    }

    @Test
    @DisplayName("路径不存在：404 中文文案，不是 Boot 默认错误页")
    void unknownPathIs404() {
        HttpResponse<String> res = send("GET", "/redis/nope", null, null);

        assertEquals(404, res.statusCode(), res.body());
        assertTrue(res.body().contains("接口不存在：/redis/nope"), res.body());
        assertFalse(res.body().contains("\"error\":\"Not Found\""), res.body());
    }

    @Test
    @DisplayName("方法不支持：405，不是 500")
    void wrongMethodIs405() {
        HttpResponse<String> res = send("PUT", "/redis/cache/k", "{}", "application/json");

        assertEquals(405, res.statusCode(), res.body());
        assertTrue(res.body().contains("不支持 PUT 方法"), res.body());
    }

    @Test
    @DisplayName("Content-Type 不是 JSON：415，不落到兜底变 500")
    void wrongContentTypeIs415() {
        HttpResponse<String> res = send("POST", "/redis/cache/k",
                "{\"value\":\"v\",\"ttlSeconds\":60}", "text/plain");

        assertEquals(415, res.statusCode(), res.body());
        assertTrue(res.body().contains("请用 application/json 提交请求体"), res.body());
    }

    @Test
    @DisplayName("合法请求仍是 200，错误出口没有误伤正常路径")
    void validRequestStillWorks() {
        HttpResponse<String> res = send("POST", "/redis/cache/k",
                "{\"value\":\"v\",\"ttlSeconds\":60}", "application/json");

        assertEquals(200, res.statusCode(), res.body());
    }

    @Test
    @DisplayName("自增的 ttlSeconds 为 0 或负数：400 拦在 Lua 之前，不能 200 后 key 当场被删")
    void counterNonPositiveTtlIsRejected() {
        for (String ttl : new String[]{"0", "-5"}) {
            HttpResponse<String> res = send("GET", "/redis/counter/probe?ttlSeconds=" + ttl, null, null);

            assertEquals(400, res.statusCode(), "ttl=" + ttl + " body=" + res.body());
            assertTrue(res.body().contains("ttl 必须是正数，收到 " + ttl), res.body());
        }
    }

    @Test
    @DisplayName("自增的 ttlSeconds 超出 Redis 上限：400，不是 invalid expire time 的 500")
    void counterHugeTtlIsRejected() {
        HttpResponse<String> res = send("GET", "/redis/counter/probe?ttlSeconds=9999999999999999", null, null);

        assertEquals(400, res.statusCode(), res.body());
        assertTrue(res.body().contains("Redis 上限"), res.body());
        assertFalse(res.body().contains("invalid expire time"), res.body());
    }

    @Test
    @DisplayName("限流阈值为 0 或负数：400，不能把这个 name 恒 429 封死")
    void limitNonPositiveLimitIsRejected() {
        for (String limit : new String[]{"0", "-3"}) {
            HttpResponse<String> res = send("GET", "/redis/limit/probe?limit=" + limit, null, null);

            assertEquals(400, res.statusCode(), "limit=" + limit + " body=" + res.body());
            assertTrue(res.body().contains("limit 必须是正整数，收到 " + limit), res.body());
        }
    }

    @Test
    @DisplayName("缓存值为 null：400，不能 200 写进去却永远读不到")
    void nullCacheValueIsRejected() {
        HttpResponse<String> res = send("POST", "/redis/cache/nullable",
                "{\"value\":null,\"ttlSeconds\":30}", "application/json");

        assertEquals(400, res.statusCode(), res.body());
        assertTrue(res.body().contains("缓存值不能为 null"), res.body());
    }

    @Test
    @DisplayName("缓存未命中：404 带 ProblemDetail 信封，不是零字节 body")
    void cacheMissCarriesProblemDetail() {
        HttpResponse<String> res = send("GET", "/redis/cache/never-written", null, null);

        assertEquals(404, res.statusCode(), res.body());
        assertTrue(res.body().contains("缓存未命中：never-written"), res.body());
        assertTrue(res.body().contains("\"status\":404"), res.body());
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        try {
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求被中断", e);
        }
    }
}