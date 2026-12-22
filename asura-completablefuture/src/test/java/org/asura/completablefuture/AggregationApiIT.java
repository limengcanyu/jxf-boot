package org.asura.completablefuture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层测试：真起 Tomcat 验证聚合接口的契约。
 *
 * <p>单元测试直接构造 controller，跑不到序列化、路由与参数绑定。这里补齐三件事：
 * JSON 字段名（改 record 字段会立刻变红）、路径参数类型转换（非数字应 400）、
 * 以及"并行确实生效"这个对外承诺能不能从响应体里看出来。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AggregationApiIT {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final Pattern COST = Pattern.compile("\"costMillis\":(\\d+)");

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("GET /api/products/{id} 返回三块数据，字段名与顺序稳定")
    void aggregatesThreeDownstreams() {
        HttpResponse<String> res = get("/api/products/1");

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body())
                .contains("\"product\":{")
                .contains("\"id\":1")
                .contains("\"name\":\"示例商品-1\"")
                .contains("\"stock\":{")
                .contains("\"available\":25")
                .contains("\"reviews\":[")
                .contains("\"user\":\"u1\"")
                .contains("\"score\":5")
                .contains("\"costMillis\":");
    }

    @Test
    @DisplayName("聚合耗时远低于串行的 240ms，说明三路确实是并行发的")
    void costReflectsParallelExecution() {
        HttpResponse<String> res = get("/api/products/2");
        assertThat(res.statusCode()).isEqualTo(200);

        Matcher matcher = COST.matcher(res.body());
        assertThat(matcher.find()).as("响应里应带 costMillis：%s", res.body()).isTrue();
        long cost = Long.parseLong(matcher.group(1));

        assertThat(cost).as("并行约 100ms，串行会 >= 240ms").isLessThan(240L);
    }

    @Test
    @DisplayName("路径参数不是数字：400，且点名叫错的参数（默认响应只有一个 Bad Request）")
    void nonNumericIdIsBadRequest() {
        HttpResponse<String> res = get("/api/products/abc");

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body())
                .contains("\"code\":\"BAD_REQUEST\"")
                .contains("参数 id 需要 Long 类型")
                .contains("abc")
                // 默认响应才有的字段：出现就说明 advice 没接住
                .doesNotContain("\"timestamp\"")
                .doesNotContain("\"path\"");
    }

    @Test
    @DisplayName("超出 Long 范围的 id 同样是 400 + 本模块信封")
    void overflowingIdIsBadRequest() {
        HttpResponse<String> res = get("/api/products/99999999999999999999");

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("\"code\":\"BAD_REQUEST\"").contains("99999999999999999999");
    }

    @Test
    @DisplayName("路径不存在：404 + NOT_FOUND，不是 Spring 默认的英文 Not Found")
    void unknownPathIsNotFound() {
        HttpResponse<String> res = get("/api/nope");

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.body())
                .contains("\"code\":\"NOT_FOUND\"")
                .contains("资源不存在：/api/nope")
                .doesNotContain("\"timestamp\"");
    }

    @Test
    @DisplayName("动词不对：405 + METHOD_NOT_ALLOWED，并说明支持 GET")
    void wrongMethodIsMethodNotAllowed() {
        HttpResponse<String> res = send("POST", "/api/products/1");

        assertThat(res.statusCode()).isEqualTo(405);
        assertThat(res.body())
                .contains("\"code\":\"METHOD_NOT_ALLOWED\"")
                .contains("POST")
                .contains("GET")
                .doesNotContain("\"timestamp\"");
    }

    private HttpResponse<String> get(String path) {
        return send("GET", path);
    }

    private HttpResponse<String> send(String method, String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("GET " + path + " 失败", e);
        }
    }
}