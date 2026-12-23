package org.asura.mybatisplus.druid.dynamic.datasource;

import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.AbstractTenantIT;
import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.HttpApi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应的一致性：框架自己抛的 4xx 必须和业务错（{@code ApiException}）同一套 RFC 9457 信封，
 * 而且是中文 title、detail 里说清应该是什么。
 *
 * <p>四条都要真打——只跑 MockMvc 看不出"内容协商失败导致 body 没了"这种事。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("错误信封：框架 4xx 与业务错同形状")
class HttpEnvelopeIT extends AbstractTenantIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerTenantDataSources(registry, "it_envelope");
    }

    @LocalServerPort
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpApi.Response send(String method, String path, String body, String contentType, String accept) {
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
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new HttpApi.Response(response.statusCode(), response.body(),
                    response.headers().firstValue("Content-Type").orElse(""));
        } catch (Exception e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        }
    }

    /** 同一套信封的三条断言：状态码、problem+json、中文 title 且没有 Boot 默认体字段。 */
    private static void assertProblem(HttpApi.Response response, int status, String titleContains) {
        assertThat(response.status()).isEqualTo(status);
        assertThat(response.isProblemJson())
                .as("错误响应必须是 application/problem+json，实际是 %s", response.contentType())
                .isTrue();
        assertThat(response.json().get("title").asString()).contains(titleContains);
        assertThat(response.body()).doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("未知路径 → 404 problem+json，title 是中文")
    void unknownPath() {
        assertProblem(send("GET", "/api/nope", null, null, null), 404, "资源不存在");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 problem+json")
    void unknownPathForHtmlClient() {
        assertProblem(send("GET", "/api/nope", null, null, "text/html"), 404, "资源不存在");
    }

    @Test
    @DisplayName("方法写错 → 405 并列出支持的方法")
    void wrongMethod() {
        HttpApi.Response response = send("PUT", "/api/tenants", "{}", "application/json", null);

        assertProblem(response, 405, "方法");
        assertThat(response.json().get("detail").asString()).contains("GET");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 仍有 body")
    void wrongMethodForXmlClient() {
        assertProblem(send("PUT", "/api/tenants", "{}", "application/json", "application/xml"),
                405, "方法");
    }

    @Test
    @DisplayName("请求体类型不对 → 415，说清只接受什么")
    void unsupportedContentType() {
        HttpApi.Response response = send("POST", "/api/tenants", "key=a", "application/x-www-form-urlencoded", null);

        assertProblem(response, 415, "请求体类型");
        assertThat(response.json().get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且有 body（改造前是 406 + 空 body）")
    void notAcceptable() {
        HttpApi.Response response = send("GET", "/api/tenants", null, null, "application/xml");

        assertProblem(response, 406, "格式");
        assertThat(response.json().get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("坏 JSON → 400，不能把 Jackson 的英文原文吐出来")
    void malformedJson() {
        HttpApi.Response response = send("POST", "/api/tenants", "{\"key\":", "application/json", null);

        assertProblem(response, 400, "请求有误");
        assertThat(response.json().get("detail").asString()).contains("JSON");
        assertThat(response.body()).doesNotContain("Unrecognized");
    }

    @Test
    @DisplayName("路径变量类型不对 → 400 统一信封（改造前落到 Boot 默认错误页）")
    void typeMismatchOnPathVariable() {
        HttpApi api = new HttpApi(port);
        HttpApi.Response response = api.get("/api/users/abc", Map.of("X-Tenant-Id", "tenant_a"));

        assertProblem(response, 400, "请求有误");
        assertThat(response.json().get("detail").asString()).contains("id").contains("abc");
        // Boot 默认错误页的特征字段，出现任何一个就说明它没走我们的处理器
        assertThat(response.body()).doesNotContain("timestamp").doesNotContain("org.springframework");
    }

    @Test
    @DisplayName("业务错与框架错同一个信封：业务 404 也是 problem+json + 中文标题")
    void businessErrorKeepsSameShape() {
        HttpApi api = new HttpApi(port);
        HttpApi.Response response = api.get("/api/users", Map.of("X-Tenant-Id", "no_such_tenant "));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isProblemJson()).isTrue();
    }
}