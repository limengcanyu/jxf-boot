package org.asura.arthas;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 契约：报价的三档折扣、字段校验、诊断自检接口。
 *
 * <p>**排除 arthas 自动配置**：测试 JVM 里 attach agent 既慢又没有断言价值，
 * 而 {@code ArthasConfiguration} 不提供 {@code arthas.enabled} 开关，只能用
 * {@code spring.autoconfigure.exclude} 关掉。断言的是业务接口，不是 agent。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.autoconfigure.exclude=com.alibaba.arthas.spring.ArthasConfiguration,"
                + "com.alibaba.arthas.spring.endpoints.ArthasEndPointAutoConfiguration"
})
class QuoteApiIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    int port;

    @Test
    void quotesTwoItemsWithoutDiscount() throws Exception {
        JsonNode body = post("/api/orders/quote",
                "{\"lines\":[{\"sku\":\"A-1\",\"unitPriceCents\":1999,\"quantity\":2}]}");

        assertThat(body.get("itemCount").asInt()).isEqualTo(2);
        assertThat(body.get("discountPercent").asInt()).isZero();
        assertThat(body.get("totalCents").asLong()).isEqualTo(3998);
        assertThat(body.get("totalYuan").asString()).isEqualTo("39.98");
    }

    @Test
    void quotesFiveItemsWithFifteenPercent() throws Exception {
        JsonNode body = post("/api/orders/quote", """
                {"lines":[{"sku":"A-1","unitPriceCents":1999,"quantity":3},
                          {"sku":"B-2","unitPriceCents":500,"quantity":2}]}
                """);

        assertThat(body.get("subtotalCents").asLong()).isEqualTo(6997);
        assertThat(body.get("discountPercent").asInt()).isEqualTo(15);
        assertThat(body.get("totalCents").asLong()).isEqualTo(5948);
    }

    @Test
    void rejectsZeroQuantityWithFieldError() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"lines\":[{\"sku\":\"A-1\",\"unitPriceCents\":1999,\"quantity\":0}]}")));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/problem+json");
        JsonNode problem = MAPPER.readTree(response.body());
        assertThat(problem.get("lines[0].quantity").asString()).contains("quantity");
    }

    @Test
    void rejectsEmptyLines() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"lines\":[]}")));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("lines").asString()).contains("lines");
    }

    @Test
    void exposesDiagnosticsStateWithoutTunnelServer() throws Exception {
        JsonNode body = get("/api/diagnostics/state");

        assertThat(body.get("applicationName").asString()).isEqualTo("asura-arthas");
        assertThat(body.get("agentId").asString()).isEqualTo("asura-arthas-demo");
        assertThat(body.get("telnetPort").asInt()).isEqualTo(3658);
        assertThat(body.get("httpPort").asInt()).isEqualTo(8563);
        assertThat(body.get("tunnelEnabled").asBoolean()).isFalse();
        assertThat(body.get("tunnelServer").isNull()).isTrue();
    }

    @Test
    void pings() throws Exception {
        JsonNode body = get("/api/diagnostics/ping");

        assertThat(body.get("pong").asBoolean()).isTrue();
        assertThat(body.get("applicationName").asString()).isEqualTo("asura-arthas");
    }

    @Test
    void rejectsMissingUnitPriceInsteadOfQuotingZero() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"lines\":[{\"sku\":\"A-1\",\"quantity\":2}]}")));

        assertThat(response.statusCode())
                .as("少给 unitPriceCents 时不能静默按 0 元报价")
                .isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("lines[0].unitPriceCents").asString())
                .contains("unitPriceCents");
    }

    @Test
    void rejectsNullLine() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"lines\":[null]}")));

        assertThat(response.statusCode())
                .as("级联校验会跳过 null 元素，没有元素级 @NotNull 就会在拆包时 NPE → 500")
                .isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("lines[0]").asString())
                .contains("订单行不能为空");
    }

    @Test
    void unknownPathAndWrongMethodDoNotBecome500() throws Exception {
        HttpResponse<String> notFound = send(HttpRequest.newBuilder(uri("/api/nope")).GET());
        assertThat(notFound.statusCode()).isEqualTo(404);

        HttpResponse<String> wrongMethod = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .PUT(HttpRequest.BodyPublishers.noBody()));
        assertThat(wrongMethod.statusCode()).isEqualTo(405);

        HttpResponse<String> wrongMediaType = send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("hello")));
        assertThat(wrongMediaType.statusCode()).isEqualTo(415);
    }

    @Test
    void answersFrameworkErrorsInChinese() throws Exception {
        JsonNode notFound = MAPPER.readTree(send(HttpRequest.newBuilder(uri("/api/nope")).GET()).body());
        assertThat(notFound.get("title").asString()).isEqualTo("资源不存在");
        assertThat(notFound.get("detail").asString()).isEqualTo("资源不存在：/api/nope");

        JsonNode wrongMethod = MAPPER.readTree(send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .DELETE()).body());
        assertThat(wrongMethod.get("title").asString()).isEqualTo("请求方法不支持");
        assertThat(wrongMethod.get("detail").asString()).isEqualTo("请求方法不支持：DELETE");

        JsonNode wrongMediaType = MAPPER.readTree(send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("hello"))).body());
        assertThat(wrongMediaType.get("title").asString()).isEqualTo("Content-Type 不支持");

        HttpResponse<String> notAcceptable = send(HttpRequest.newBuilder(uri("/api/diagnostics/ping"))
                .header("Accept", "text/plain")
                .GET());
        assertThat(notAcceptable.statusCode()).isEqualTo(406);
        assertThat(notAcceptable.body()).as("406 不能是空体").isNotBlank();
        JsonNode problem = MAPPER.readTree(notAcceptable.body());
        assertThat(problem.get("title").asString()).isEqualTo("无法满足 Accept");
        assertThat(notAcceptable.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/problem+json");
    }

    @Test
    void rejectsFloatingPointUnitPriceInsteadOfTruncating() throws Exception {
        HttpResponse<String> response = postRaw("""
                {"lines":[{"sku":"A-1","unitPriceCents":19.99,"quantity":1}]}
                """);

        assertThat(response.statusCode())
                .as("19.99 分截断成 19 分会静默报出 0.19 元，必须 400")
                .isEqualTo(400);
        JsonNode problem = MAPPER.readTree(response.body());
        assertThat(problem.get("title").asString()).isEqualTo("请求体格式错误");
        assertThat(problem.get("lines[0].unitPriceCents").asString()).isEqualTo("字段类型不合法");
    }

    @Test
    void rejectsNegativeFractionInsteadOfQuotingZero() throws Exception {
        HttpResponse<String> response = postRaw("""
                {"lines":[{"sku":"A-1","unitPriceCents":-0.5,"quantity":1}]}
                """);

        assertThat(response.statusCode())
                .as("-0.5 截断成 0 会绕过 @PositiveOrZero，算出 0 元报价")
                .isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("lines[0].unitPriceCents").asString())
                .isEqualTo("字段类型不合法");
    }

    @Test
    void rejectsFractionalQuantity() throws Exception {
        HttpResponse<String> response = postRaw("""
                {"lines":[{"sku":"A-1","unitPriceCents":100,"quantity":1.9}]}
                """);

        assertThat(response.statusCode())
                .as("1.9 件截断成 1 件会少算一件的钱，必须 400")
                .isEqualTo(400);
        assertThat(MAPPER.readTree(response.body()).get("title").asString()).isEqualTo("请求体格式错误");
    }

    @Test
    void reportsUnreadableJsonInChinese() throws Exception {
        HttpResponse<String> response = postRaw("{bad");

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode problem = MAPPER.readTree(response.body());
        assertThat(problem.get("title").asString()).isEqualTo("请求体格式错误");
        assertThat(problem.get("detail").asString()).contains("请求体无法解析");
    }

    private JsonNode get(String path) throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri(path)).GET());
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private JsonNode post(String path, String body) throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private HttpResponse<String> postRaw(String body) throws Exception {
        return send(HttpRequest.newBuilder(uri("/api/orders/quote"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws IOException, InterruptedException {
        return client.send(builder.timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
