package org.asura.custom.starter.test;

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
 * 使用方视角的契约测试：starter 装配出来的能力，通过 HTTP 看到的是什么样。
 *
 * <p>这里断言的是"使用者能观察到的东西"——生效配置、签名值、错误码，
 * 而不是 starter 内部怎么建 Bean；内部装配由 asura-custom-starter 的
 * {@code AcmeAutoConfigurationTest} 用 ApplicationContextRunner 覆盖。
 *
 * <p>签名期望值由 Python 的 {@code hmac.new(b"demo-secret", b"hello", sha256)} 独立算出，
 * 不是从被测实现里抄的——否则测试只能证明"它跟昨天一致"，证明不了"签对了"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AcmeApiIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    int port;

    @Test
    void exposesEffectiveConfigurationWithoutLeakingApiKey() throws Exception {
        JsonNode body = get("/api/acme/info");

        assertThat(body.get("enabled").asBoolean()).isTrue();
        assertThat(body.get("baseUrl").asString()).isEqualTo("https://acme.example.com");
        assertThat(body.get("checkLocation").asBoolean()).isTrue();
        assertThat(body.get("loginTimeout").asString()).isEqualTo("2000ms");
        assertThat(body.get("apiKeyConfigured").asBoolean()).isTrue();
        assertThat(body.toString()).doesNotContain("demo-secret");
    }

    @Test
    void signsPayloadWithConfiguredKey() throws Exception {
        HttpResponse<String> response = post("/api/acme/sign", "{\"payload\":\"hello\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("algorithm").asString()).isEqualTo("HmacSHA256");
        assertThat(body.get("signature").asString())
                .isEqualTo("2d202fd8969c3ba34fa1956d674cbe8cba425cf86b63c78641fd199d350e089d");
        assertThat(body.get("payloadLength").asInt()).isEqualTo(5);
    }

    @Test
    void rejectsMissingPayloadWithProblemDetail() throws Exception {
        HttpResponse<String> response = post("/api/acme/sign", "{}");

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode problem = MAPPER.readTree(response.body());
        assertThat(problem.get("status").asInt()).isEqualTo(400);
        assertThat(problem.get("detail").asString()).isEqualTo("payload 不能为空");
    }

    @Test
    void acceptsSubdomainAndRejectsForeignHost() throws Exception {
        assertThat(get("/api/acme/location?host=api.acme.example.com").get("allowed").asBoolean()).isTrue();
        assertThat(get("/api/acme/location?host=evil.com").get("allowed").asBoolean()).isFalse();
        // 后缀伪装：acme.example.com.evil.com 不是子域，必须拒绝
        assertThat(get("/api/acme/location?host=acme.example.com.evil.com").get("allowed").asBoolean()).isFalse();
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("GET %s -> %s", path, response.body()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
