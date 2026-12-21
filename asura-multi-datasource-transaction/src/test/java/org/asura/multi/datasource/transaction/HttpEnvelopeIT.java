package org.asura.multi.datasource.transaction;

import org.asura.test.container.AbstractMySQLMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误信封的一致性：框架自己抛的 4xx 必须和业务错同一个问题详情（problem+json）、同样的中文标题，
 * 而且不管客户端 {@code Accept} 要什么，错误体都要写得出来。
 *
 * <p>为什么 MockMvc 不够：①{@code @RestControllerAdvice} 只覆盖 DispatcherServlet 抛的异常，
 * <b>没被接住的异常落到容器 {@code /error}</b>——那条路径 MockMvc 走不到，真打端口才能看到
 * {@code {timestamp,status,error,trace,...}} 和整条堆栈；②{@code Accept: application/xml} 时错误响应
 * 自己也会走内容协商，协商失败就没 body，这个也只有真端口能暴露。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(scripts = "/db/schema-mysql.sql")
@DisplayName("错误信封：框架 4xx 与业务错同形状")
class HttpEnvelopeIT extends AbstractMySQLMongoIntegrationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.execute("delete from platform_salary_item");
    }

    private HttpResponse<String> send(String method, String path, String accept) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (accept != null) {
            builder.header("Accept", accept);
        }
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求被中断", e);
        }
    }

    /** 共用断言：状态码、problem+json、中文标题、type、instance 指回路径，且 body 里没有内部堆栈。 */
    private JsonNode assertProblem(HttpResponse<String> response, int status, String title, String instance) {
        assertThat(response.statusCode())
                .as("状态码不对，body=%s", response.body())
                .isEqualTo(status);
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        assertThat(contentType)
                .as("错误响应必须是 application/problem+json，实际是 %s，body=%s", contentType, response.body())
                .startsWith("application/problem+json");

        String body = response.body();
        // 落到容器 /error 时 body 里是整条堆栈（devtools 把 include-stacktrace 设成 always）
        assertThat(body).doesNotContain("org.springframework").doesNotContain("at java.base")
                .doesNotContain("\"trace\"").doesNotContain("\"timestamp\"");

        JsonNode json = MAPPER.readTree(body);
        assertThat(json.get("title").asString()).isEqualTo(title);
        assertThat(json.get("type").asString()).isEqualTo("about:blank");
        assertThat(json.get("instance").asString()).isEqualTo(instance);
        return json;
    }

    private void createItem(String itemCode, String itemName) {
        assertThat(send("POST", "/platform-salary-item?itemCode=" + itemCode + "&itemName=" + itemName, null)
                .statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("未知路径 → 404「接口不存在」，不是 No static resource")
    void unknownPath() {
        JsonNode json = assertProblem(send("GET", "/api/nope", null), 404, "接口不存在", "/api/nope");
        assertThat(json.get("detail").asString()).contains("GET").contains("/api/nope");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 problem+json，不是 Whitelabel 错误页")
    void unknownPathForHtmlClient() {
        HttpResponse<String> response = send("GET", "/api/nope", "text/html");

        assertProblem(response, 404, "接口不存在", "/api/nope");
        assertThat(response.body()).doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("方法写错 → 405，并列出支持的方法（原来落到 /error 带完整堆栈）")
    void wrongMethod() {
        // 集合路径上只挂了 POST（GET 在 /{itemCode} 上），所以 supported 只有一项
        JsonNode json = assertProblem(send("PUT", "/platform-salary-item", null), 405, "请求方法不支持",
                "/platform-salary-item");
        assertThat(json.get("detail").asString()).isEqualTo("该接口只支持 POST，收到 PUT");
        assertThat(json.get("supported").toString()).isEqualTo("[\"POST\"]");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 仍有 body")
    void wrongMethodForXmlClient() {
        HttpResponse<String> response = send("PUT", "/platform-salary-item", "application/xml");

        assertProblem(response, 405, "请求方法不支持", "/platform-salary-item");
        assertThat(response.body()).isNotBlank();
    }

    @Test
    @DisplayName("业务 404 → problem+json 带 detail（改前是 404 + 空 body）")
    void businessNotFoundHasBody() {
        JsonNode json = assertProblem(send("GET", "/platform-salary-item/NOPE", null), 404, "资源不存在",
                "/platform-salary-item/NOPE");
        assertThat(json.get("detail").asString()).isEqualTo("薪资项不存在：NOPE");
    }

    @Test
    @DisplayName("业务 404 + Accept: application/xml → 仍是 404 信封，不是空 body")
    void businessNotFoundForXmlClient() {
        HttpResponse<String> response = send("GET", "/platform-salary-item/NOPE", "application/xml");

        assertProblem(response, 404, "资源不存在", "/platform-salary-item/NOPE");
        assertThat(response.body()).isNotBlank();
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且有 body（改前是 406 + 空 body）")
    void notAcceptable() {
        createItem("ITEM_XML", "基本工资");

        JsonNode json = assertProblem(send("GET", "/platform-salary-item/ITEM_XML", "application/xml"),
                406, "无法产出客户端要求的格式", "/platform-salary-item/ITEM_XML");
        assertThat(json.get("detail").asString()).contains("application/json");
        assertThat(json.get("producible").toString()).contains("application/json");
    }

    @Test
    @DisplayName("?failAfter=abc → 400 回参数名与原值（原来是 Invalid boolean value [abc]）")
    void typeMismatch() {
        JsonNode json = assertProblem(
                send("POST", "/platform-salary-item/aggregate?itemCode=A1&failAfter=abc", null),
                400, "参数类型不匹配", "/platform-salary-item/aggregate");
        assertThat(json.get("detail").asString()).contains("failAfter").contains("abc");
    }

    @Test
    @DisplayName("缺必填参数 → 400 回参数名（原来是 Required request parameter ... is not present + 堆栈）")
    void missingParameter() {
        JsonNode json = assertProblem(send("POST", "/platform-salary-item", null), 400, "缺少必需参数",
                "/platform-salary-item");
        assertThat(json.get("detail").asString()).contains("itemCode");
    }

    @Test
    @DisplayName("业务失败 → 500 固定话术，不漏「模拟业务失败」原文")
    void businessFailureIs500WithoutDetails() {
        JsonNode json = assertProblem(
                send("POST", "/platform-salary-item/aggregate?itemCode=ITEM_FAIL&failAfter=true", null),
                500, "业务执行失败", "/platform-salary-item/aggregate");
        assertThat(json.get("detail").asString()).isEqualTo("处理失败，相关写入已全部回滚，请整单重试");
    }
}