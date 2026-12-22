package org.asura.custom.starter.test.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误出口的契约：404 / 405 / 415 / 406 / 报文不可读，都必须是同一套 problem+json。
 *
 * <p>这个模块带 body 的 POST 端点，所以 415 和 400(报文不可读) 在真机上真的打得出来——
 * 别的模块只能用单元测试冒充 415，这里可以走全链路，包括 Tomcat 的错误派发。
 *
 * <p>断言里刻意检查 {@code trace} 字段不存在：之前这些请求全落到容器 {@code /error}，
 * body 里带着整条堆栈和内部类名。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorEnvelopeIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    int port;

    @Test
    @DisplayName("404 走统一信封，不带堆栈")
    void notFoundUsesProblemDetail() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/nope")).GET());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                value -> assertThat(value).startsWith("application/problem+json"));
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("title").asString()).isEqualTo("资源不存在");
        assertThat(body.has("trace")).isFalse();
        assertThat(response.body()).doesNotContain("NoResourceFoundException", "at org.springframework");
    }

    @Test
    @DisplayName("405 保留 Allow 头，body 说清支持哪些方法")
    void methodNotAllowedKeepsAllowHeader() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/acme/info"))
                .method("PUT", HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(405);
        assertThat(response.headers().firstValue("Allow")).hasValueSatisfying(
                value -> assertThat(value).contains("GET"));
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("title").asString()).isEqualTo("请求方法不支持");
        assertThat(body.get("detail").asString()).contains("GET", "PUT");
    }

    @Test
    @DisplayName("415 走统一信封，并保留 Accept 建议")
    void unsupportedMediaTypeUsesProblemDetail() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/acme/sign"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("plain text")));

        assertThat(response.statusCode()).isEqualTo(415);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("title").asString()).isEqualTo("请求体类型不支持");
        assertThat(body.get("detail").asString()).contains("text/plain");
        assertThat(body.has("trace")).isFalse();
    }

    @Test
    @DisplayName("报文不可读 → 400 统一信封，不回解析器原文")
    void unreadableBodyUsesProblemDetail() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/acme/sign"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{oops")));

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("title").asString()).isEqualTo("请求不合法");
        assertThat(body.get("detail").asString()).isEqualTo("请求体不是合法 JSON，请检查字段名与引号");
        assertThat(body.has("trace")).isFalse();
    }

    @Test
    @DisplayName("业务校验失败 400：标题中文，detail 是业务文案")
    void businessValidationUsesProblemDetail() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/acme/sign"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"payload\":\"\"}")));

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("title").asString()).isEqualTo("请求不合法");
        assertThat(body.get("detail").asString()).isEqualTo("payload 不能为空");
        assertThat(body.get("instance").asString()).isEqualTo("/api/acme/sign");
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        HttpRequest request = builder.timeout(Duration.ofSeconds(10)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}