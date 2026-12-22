package org.asura.postgresql;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.test.container.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真起 Tomcat 验「框架层失败」的状态码与响应体。
 *
 * <p>为什么单测不够：{@code ApiExceptionHandlerTest} 是直接 new handler 调的，
 * 它证明不了"Spring 会不会把这条异常交给这个 advice"，也证明不了拦截器、内容协商、
 * 消息转换器有没有插一脚。404/405/415 这三类恰恰都在 handler 之外产生。</p>
 *
 * <p>为什么只断言状态码也不够：本模块的兜底会把 {@code ErrorResponse} 的 4xx 原样转发，
 * 状态码一直是对的，只有响应体（title/detail）在"要不要中文"上漂移过——所以每条都断言 body。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpErrorShapeIT extends AbstractPostgresIntegrationTest {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private CompanyService companyService;

    @Test
    @DisplayName("PUT 把必填字段改成空白：400 参数校验失败，库里原名不变")
    void blankFieldOnUpdateReturns400() {
        String tenant = "tenant_shape_" + UUID.randomUUID().toString().substring(0, 8);
        Long id;
        TenantContext.set(tenant);
        try {
            id = companyService.create("形状甲", "IT", new BigDecimal("1.00"), null).getId();
        } finally {
            TenantContext.clear();
        }

        HttpResponse<String> res = send("PUT", "/companies/" + id, "{\"name\":\"   \"}", "application/json", tenant);

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("参数校验失败").contains("name");

        HttpResponse<String> after = send("GET", "/companies/" + id, null, "application/json", tenant);
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat(after.body()).contains("形状甲");
    }

    @Test
    @DisplayName("路径不存在：404 problem+json，title 是中文，detail 带完整路径")
    void unknownPathReturns404() {
        HttpResponse<String> res = send("GET", "/no-such-endpoint", null, "application/json");

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.headers().firstValue("content-type").orElse("")).contains("application/problem+json");
        assertThat(res.body()).contains("\"title\":\"路径不存在\"").contains("/no-such-endpoint");
    }

    @Test
    @DisplayName("方法不支持：405，detail 点名方法与该路径支持的方法")
    void wrongMethodReturns405() {
        HttpResponse<String> res = send("DELETE", "/companies", null, "application/json");

        assertThat(res.statusCode()).isEqualTo(405);
        assertThat(res.body()).contains("请求方法不支持").contains("DELETE").contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不支持：415，而不是 500")
    void wrongContentTypeReturns415() {
        HttpResponse<String> res = send("POST", "/companies", "hi", "text/plain");

        assertThat(res.statusCode()).isEqualTo(415);
        assertThat(res.body()).contains("Content-Type 不支持").contains("text/plain");
    }

    @Test
    @DisplayName("字段校验失败：400，detail 逐字段列出原因")
    void invalidBodyReturns400() {
        HttpResponse<String> res = send("POST", "/companies", "{\"name\":\"\"}", "application/json");

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("参数校验失败").contains("name");
    }

    @Test
    @DisplayName("业务 404 与框架 404 形状一致：都是 problem+json 的 404")
    void businessNotFoundSharesShape() {
        HttpResponse<String> res = send("GET", "/companies/99999999", null, "application/json");

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.headers().firstValue("content-type").orElse("")).contains("application/problem+json");
        assertThat(res.body()).contains("\"status\":404");
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType) {
        return send(method, path, body, contentType, null);
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType, String tenantId) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", contentType);
        if (tenantId != null) {
            builder.header("X-Tenant-Id", tenantId);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        try {
            return CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path + " 请求失败", e);
        }
    }
}