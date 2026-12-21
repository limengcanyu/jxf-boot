package org.asura.elasticsearch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.asura.elasticsearch.domain.Product;
import org.asura.test.container.AbstractElasticsearchIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 错误信封的一致性：框架自己抛的 4xx 必须和业务错同一个问题详情（problem+json）、同样的中文标题，
 * 而且不管客户端 {@code Accept} 要什么，错误体都要写得出来。
 *
 * <p>只跑 MockMvc 看不出内容协商失败——{@code Accept: application/xml} 打 406 时 body 是空的，
 * 那是"错误响应自己产不出来"，只有真打端口才暴露。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("错误信封：框架 4xx 与业务错同形状")
class HttpEnvelopeIT extends AbstractElasticsearchIntegrationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Path DUMP = Path.of("/tmp/env8097.txt");

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @Autowired
    private ElasticsearchOperations operations;

    /** 只建空索引：404 与 406 的用例需要"ES 正常但查不到东西"，不建索引会先撞 503。 */
    @BeforeEach
    void prepareIndex() {
        IndexOperations indexOps = operations.indexOps(Product.class);
        if (!indexOps.exists()) {
            indexOps.createWithMapping();
        }
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType, String accept) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if (accept != null) {
            builder.header("Accept", accept);
        }
        if ("GET".equals(method)) {
            builder.GET();
        } else if ("DELETE".equals(method)) {
            builder.DELETE();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        }
        try {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求被中断", e);
        }
    }

    private static String contentType(HttpResponse<String> response) {
        return response.headers().firstValue("Content-Type").orElse("");
    }

    private void dump(HttpResponse<String> response) {
        try {
            Files.writeString(DUMP, response.statusCode() + " | " + contentType(response) + " | "
                    + response.body() + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // 只是为了抓改前快照，失败不影响断言
        }
    }

    /** 三条共用断言：状态码、problem+json、中文标题。 */
    private void assertProblem(HttpResponse<String> response, int status, String title) {
        dump(response);
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(contentType(response))
                .as("错误响应必须是 application/problem+json，实际是 %s", contentType(response))
                .startsWith("application/problem+json");
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("title").asString()).isEqualTo(title);
    }

    @Test
    @DisplayName("未知路径 → 404，标题是中文")
    void unknownPath() {
        assertProblem(send("GET", "/api/nope", null, null, null), 404, "资源不存在");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 problem+json，不是错误页")
    void unknownPathForHtmlClient() {
        HttpResponse<String> response = send("GET", "/api/nope", null, null, "text/html");

        assertProblem(response, 404, "资源不存在");
        assertThat(response.body()).doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("方法写错 → 405，并列出支持的方法")
    void wrongMethod() {
        HttpResponse<String> response = send("PUT", "/api/products", "{}", "application/json", null);

        assertProblem(response, 405, "请求方法不支持");
        assertThat(MAPPER.readTree(response.body()).get("detail").asString()).contains("POST").contains("PUT");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 仍有 body")
    void wrongMethodForXmlClient() {
        assertProblem(send("PUT", "/api/products", "{}", "application/json", "application/xml"),
                405, "请求方法不支持");
    }

    @Test
    @DisplayName("请求体类型不对 → 415，说清只接受 JSON")
    void unsupportedContentType() {
        HttpResponse<String> response = send("POST", "/api/products", "name=a", "text/plain", null);

        assertProblem(response, 415, "请求体类型不支持");
        assertThat(MAPPER.readTree(response.body()).get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且有 body（改造前是 406 + 空 body）")
    void notAcceptable() {
        HttpResponse<String> response = send("GET", "/api/products/stats", null, null, "application/xml");

        assertProblem(response, 406, "无法产出客户端要求的格式");
        assertThat(MAPPER.readTree(response.body()).get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("坏 JSON → 400，形状和校验失败一致")
    void malformedJson() {
        assertProblem(send("POST", "/api/products", "{\"name\":", "application/json", null),
                400, "请求体无法解析");
    }

    @Test
    @DisplayName("业务错与框架错同一个信封：商品不存在也是 problem+json + 中文标题")
    void businessNotFound() {
        HttpResponse<String> response = send("GET", "/api/products/no-such-id", null, null, null);

        assertProblem(response, 404, "商品不存在");
        assertThat(MAPPER.readTree(response.body()).get("detail").asString()).contains("no-such-id");
    }
}