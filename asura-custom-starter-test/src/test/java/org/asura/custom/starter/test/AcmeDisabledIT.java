package org.asura.custom.starter.test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.asura.custom.starter.autoconfigure.AcmeProperties;
import org.asura.custom.starter.service.AcmeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 关掉开关后的行为。
 *
 * <p>这个类存在的唯一理由：{@code acme.enabled} 是个开关，而"开关关掉"最常见的坏结果是
 * 应用直接起不来（某个类强依赖那个 Bean）。所以第一条用例钉住"容器能起来、业务 Bean 不在、
 * 配置属性还在"；后面两条钉住"调用方拿到的是 503 而不是 500 或超时"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "acme.enabled=false")
class AcmeDisabledIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Autowired
    ApplicationContext context;

    @LocalServerPort
    int port;

    @Test
    void contextStartsWithoutAcmeServiceButKeepsProperties() {
        assertThat(context.getBeanNamesForType(AcmeService.class)).isEmpty();
        // acme.enabled 不进属性类：开关由 @ConditionalOnProperty 读原始属性，
        // 属性类里再放一个同名字段就是第二处真值
        assertThat(context.getBean(AcmeProperties.class)).isNotNull();
    }

    @Test
    void infoStillReportsConfiguration() throws Exception {
        JsonNode body = get("/api/acme/info");

        assertThat(body.get("enabled").asBoolean()).isFalse();
        assertThat(body.get("baseUrl").asString()).isEqualTo("https://acme.example.com");
        assertThat(body.get("apiKeyConfigured").asBoolean()).isTrue();
    }

    @Test
    void signReturnsServiceUnavailable() throws Exception {
        HttpResponse<String> response = post("/api/acme/sign", "{\"payload\":\"hello\"}");

        assertThat(response.statusCode()).isEqualTo(503);
        JsonNode problem = MAPPER.readTree(response.body());
        assertThat(problem.get("status").asInt()).isEqualTo(503);
        assertThat(problem.get("detail").asString()).contains("acme.enabled=false");
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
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
