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
    @DisplayName("路径参数不是数字：400，不是 500")
    void nonNumericIdIsBadRequest() {
        HttpResponse<String> res = get("/api/products/abc");

        assertThat(res.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> get(String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("GET " + path + " 失败", e);
        }
    }
}