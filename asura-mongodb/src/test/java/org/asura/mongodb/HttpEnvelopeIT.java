package org.asura.mongodb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 错误信封的一致性：框架自己抛的 4xx 必须和业务错同一个问题详情（problem+json）、同样的中文标题，
 * 而且不管客户端 {@code Accept} 要什么，错误体都要写得出来。
 *
 * <p>只看单元测试看不出两件事：①{@code spring.mvc.problemdetails.enabled} 打开后框架原文仍是英文，
 * 且不带 {@code instance}；②{@code Accept: application/xml} 打 406 时 body 是空的——那是"错误响应
 * 自己产不出来"，只有真打端口才暴露。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("错误信封：框架 4xx 与业务错同形状")
class HttpEnvelopeIT extends AbstractMongoIntegrationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Path DUMP = Path.of("/tmp/env8093.txt");

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @Autowired
    private org.asura.mongodb.repository.ProductRepository productRepository;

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

    /** 四条共用断言：状态码、problem+json、中文标题、instance 指回请求路径、body 里没有英文原话。 */
    private JsonNode assertProblem(HttpResponse<String> response, int status, String title, String instance) {
        dump(response);
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(contentType(response))
                .as("错误响应必须是 application/problem+json，实际是 %s", contentType(response))
                .startsWith("application/problem+json");
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("title").asString()).isEqualTo(title);
        assertThat(json.get("type").asString()).isEqualTo("about:blank");
        assertThat(json.get("instance").asString()).isEqualTo(instance);
        return json;
    }

    @Test
    @DisplayName("未知路径 → 404「接口不存在」，不是 No static resource")
    void unknownPath() {
        JsonNode json = assertProblem(send("GET", "/mongo/nope", null, null, null),
                404, "接口不存在", "/mongo/nope");
        assertThat(json.get("detail").asString()).doesNotContain("No static resource").contains("GET");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 problem+json，不是 Whitelabel 错误页")
    void unknownPathForHtmlClient() {
        HttpResponse<String> response = send("GET", "/mongo/nope", null, null, "text/html");

        assertProblem(response, 404, "接口不存在", "/mongo/nope");
        assertThat(response.body()).doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("方法写错 → 405，并列出支持的方法（supported 字段）")
    void wrongMethod() {
        // 用集合路径而不是 /{id}：集合同时挂 GET 与 POST，supported 才有两个值可断言
        JsonNode json = assertProblem(send("PUT", "/mongo/products", "{}", "application/json", null),
                405, "请求方法不支持", "/mongo/products");
        assertThat(json.get("detail").asString()).contains("GET/POST").contains("PUT");
        assertThat(json.get("supported").toString()).contains("GET").contains("POST");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 仍有 body（改造前是空 body）")
    void wrongMethodForXmlClient() {
        HttpResponse<String> response = send("PUT", "/mongo/products/abc", "{}", "application/json",
                "application/xml");

        assertProblem(response, 405, "请求方法不支持", "/mongo/products/abc");
        assertThat(response.body()).isNotBlank();
    }

    @Test
    @DisplayName("请求体类型不对 → 415，说清只接受 JSON（原来只说 is not supported）")
    void unsupportedContentType() {
        JsonNode json = assertProblem(send("POST", "/mongo/products", "name=a", "text/plain", null),
                415, "请求体类型不支持", "/mongo/products");
        assertThat(json.get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且有 body（改造前是 406 + 空 body）")
    void notAcceptable() {
        JsonNode json = assertProblem(send("GET", "/mongo/products/stats", null, null, "application/xml"),
                406, "无法产出客户端要求的格式", "/mongo/products/stats");
        assertThat(json.get("detail").asString()).contains("application/json");
    }

    @Test
    @DisplayName("坏 JSON → 400「请求体无法解析」（原来只说 Failed to read request）")
    void malformedJson() {
        JsonNode json = assertProblem(send("POST", "/mongo/products", "{\"name\":", "application/json", null),
                400, "请求体无法解析", "/mongo/products");
        assertThat(json.get("detail").asString()).contains("JSON");
    }

    @Test
    @DisplayName("字段类型错 → 400 指出字段，且不漏 at [Source: ...]")
    void wrongFieldType() {
        JsonNode json = assertProblem(
                send("POST", "/mongo/products", "{\"name\":\"x\",\"price\":\"abc\",\"stock\":1}",
                        "application/json", null),
                400, "请求体无法解析", "/mongo/products");
        assertThat(json.get("detail").asString()).doesNotContain("[Source");
    }

    @Test
    @DisplayName("?page=abc → 400 回参数名与原值（原来是 Failed to convert 'page'）")
    void typeMismatch() {
        JsonNode json = assertProblem(send("GET", "/mongo/products?page=abc", null, null, null),
                400, "参数类型不匹配", "/mongo/products");
        assertThat(json.get("detail").asString()).contains("page").contains("abc");
    }

    @Test
    @DisplayName("缺必填参数 → 400 回参数名（原来是 Required parameter 'quantity' is not present）")
    void missingParameter() {
        JsonNode json = assertProblem(
                send("POST", "/mongo/products/transfer?fromId=a&toId=b", null, null, null),
                400, "缺少必需参数", "/mongo/products/transfer");
        assertThat(json.get("detail").asString()).contains("quantity");
    }

    @Test
    @DisplayName("请求体字段越界 → 400「参数校验失败」+ errors 指出字段（改造前框架回英文 Invalid request content）")
    void validationFailure() {
        JsonNode json = assertProblem(
                send("POST", "/mongo/products", "{\"name\":\"   \",\"price\":0,\"stock\":1}",
                        "application/json", null),
                400, "参数校验失败", "/mongo/products");
        assertThat(json.get("errors").get("name").asString()).isEqualTo("商品名称不能为空");
        assertThat(json.get("errors").get("price").asString()).isEqualTo("价格必须大于 0");

        JsonNode tooLong = assertProblem(
                send("POST", "/mongo/products",
                        "{\"name\":\"" + "z".repeat(201) + "\",\"price\":1,\"stock\":1}",
                        "application/json", null),
                400, "参数校验失败", "/mongo/products");
        assertThat(tooLong.get("errors").get("name").asString()).isEqualTo("商品名称不能超过 200 个字符");
    }

    @Test
    @DisplayName("请求体里的 version / createdAt 不再能进库：改造前 version:9 直接 500、createdAt 能写成 1999 年")
    void serverFieldsCannotBeForged() {
        HttpResponse<String> response = send("POST", "/mongo/products",
                "{\"id\":\"forged-id\",\"version\":9,\"createdAt\":\"1999-01-01T00:00:00Z\","
                        + "\"name\":\"注入测试\",\"price\":1.00,\"stock\":1}",
                "application/json", null);

        dump(response);
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("id").asString()).isNotEqualTo("forged-id");
        assertThat(json.get("version").asLong()).isZero();
        assertThat(json.get("createdAt").asString()).doesNotStartWith("1999");

        productRepository.deleteById(json.get("id").asString());
    }

    @Test
    @DisplayName("名称两侧空格被 trim 掉：@Indexed 眼里「  键盘  」与「键盘」是两个值")
    void nameIsTrimmed() {
        HttpResponse<String> response = send("POST", "/mongo/products",
                "{\"name\":\"  空格键盘  \",\"price\":1.00,\"stock\":1}", "application/json", null);

        dump(response);
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("name").asString()).isEqualTo("空格键盘");

        productRepository.deleteById(json.get("id").asString());
    }

    @Test
    @DisplayName("业务错与框架错同一个信封：商品不存在也是 problem+json + 中文标题")
    void businessNotFound() {
        JsonNode json = assertProblem(send("GET", "/mongo/products/655000000000000000000000", null, null, null),
                404, "商品不存在", "/mongo/products/655000000000000000000000");
        assertThat(json.get("detail").asString()).contains("655000000000000000000000");
    }
}