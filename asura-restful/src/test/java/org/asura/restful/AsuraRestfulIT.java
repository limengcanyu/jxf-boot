package org.asura.restful;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端集成测试：真起 Tomcat（RANDOM_PORT，context-path /api），走真实 HTTP。
 *
 * <p>只测 MockMvc 测不到的东西——OpenAPI 文档生成、Jackson 的实际序列化格式、
 * 全局异常出口的 HTTP 状态码。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AsuraRestfulIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        // baseUrl 必须带上 context-path：RestTestClient 不会去读 server.servlet.context-path
        client = RestTestClient.bindToServer().baseUrl(rootUri()).build();
    }

    private String rootUri() {
        return "http://localhost:" + port + "/api";
    }

    private EntityExchangeResult<String> get(String uri, HttpStatus expectedStatus) {
        return client.get().uri(uri).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(String.class).returnResult();
    }

    private EntityExchangeResult<String> postJson(String uri, String body, HttpStatus expectedStatus) {
        return client.post().uri(uri).contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(String.class).returnResult();
    }

    @Test
    @DisplayName("OpenAPI 文档能生成（整改前 /v3/api-docs 500：NoSuchMethodError getGroupConfigs）")
    void apiDocsIsAvailable() throws Exception {
        EntityExchangeResult<String> response = get("/v3/api-docs", HttpStatus.OK);

        JsonNode doc = objectMapper.readTree(response.getResponseBody());
        assertThat(doc.get("openapi").asText()).startsWith("3.");
        // users / orders / health 三组均已注册
        assertThat(doc.get("paths").toString()).contains("/users").contains("/orders").contains("/health");
        assertThat(doc.get("info").get("title").asText()).isEqualTo("Asura RESTful API");
    }

    @Test
    @DisplayName("swagger-ui 静态页可访问")
    void swaggerUiIsAvailable() {
        get("/swagger-ui/index.html", HttpStatus.OK);
    }

    @Test
    @DisplayName("分页越界返回 200 + 空列表（整改前 500）")
    void pageOutOfRangeDoesNotFail() {
        EntityExchangeResult<String> response = get("/users?page=999&size=10", HttpStatus.OK);

        assertThat(response.getResponseBody()).contains("\"data\":[]");
    }

    @Test
    @DisplayName("LocalDateTime 按 yyyy-MM-dd HH:mm:ss 输出（整改前是 ISO 带 T 和小数秒）")
    void dateTimeIsFormatted() throws Exception {
        // body 是 String 时不给 Content-Type 会以 text/plain 发出去，服务端 @RequestBody 拿不到，
        // 必须显式声明 JSON
        postJson("/users",
                "{\"username\":\"ituser\",\"email\":\"it@example.com\",\"password\":\"password123\"}",
                HttpStatus.CREATED);

        EntityExchangeResult<String> response = get("/users?page=1&size=10", HttpStatus.OK);
        JsonNode createdAt = objectMapper.readTree(response.getResponseBody())
                .get("data").get("data").get(0).get("createdAt");

        assertThat(createdAt.asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("page=0 / size=101 被参数校验拦成 400（不能落到兜底分支变 500）")
    void invalidPagingParamsReturn400() {
        EntityExchangeResult<String> pageZero = get("/users?page=0", HttpStatus.BAD_REQUEST);
        assertThat(pageZero.getResponseBody()).contains("\"code\":400");

        EntityExchangeResult<String> sizeTooBig = get("/users?size=101", HttpStatus.BAD_REQUEST);
        assertThat(sizeTooBig.getResponseBody()).contains("\"code\":400");
    }

    @Test
    @DisplayName("参数越界的错误 key 就是参数名，不带方法名前缀")
    void invalidPagingParamsAreKeyedByParameterName() {
        // 控制器上有 @Validated，越界由 Hibernate Validator 的 AOP 拦下，propertyPath 是「方法名.参数名」。
        // 改前实测 data 里是 {"listUsers.page":"最小不能小于1"}，而另一条校验路径给的是 "page"——
        // 前端按字段名取不到消息，只能正则匹配。
        EntityExchangeResult<String> pageZero = get("/users?page=0", HttpStatus.BAD_REQUEST);
        assertThat(pageZero.getResponseBody()).contains("\"page\":").doesNotContain("listUsers.page");

        EntityExchangeResult<String> sizeTooBig = get("/users?size=101", HttpStatus.BAD_REQUEST);
        assertThat(sizeTooBig.getResponseBody()).contains("\"size\":").doesNotContain("listUsers.size");
    }

    @Test
    @DisplayName("订单状态非法流转回 400；status 传空串也不能炸成 500")
    void illegalOrderTransitionReturns400() throws Exception {
        EntityExchangeResult<String> created = postJson("/orders",
                "{\"userId\":\"u1\",\"totalAmount\":10.00}", HttpStatus.CREATED);
        String id = objectMapper.readTree(created.getResponseBody()).get("data").get("id").asText();

        // 待支付直接跳已完成：状态机白名单之外
        HttpResponse<String> skipped = patch("/orders/" + id + "/status?status=3");
        assertThat(skipped.statusCode()).isEqualTo(400);
        assertThat(skipped.body()).contains("待支付").contains("已完成");

        // status= 空串被转成 null，原来在 Map.of().containsKey(null) 处 NPE → 500
        HttpResponse<String> blank = patch("/orders/" + id + "/status?status=");
        assertThat(blank.statusCode()).isEqualTo(400);
        assertThat(blank.body()).contains("\"code\":400");
    }

    /** 一个客户端一个连接池：每个请求 new 一个且从不 close，会把连接堆到对端限流（见 asura-consul §8-11）。 */
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /**
     * PATCH 仍然用 JDK 的 HttpClient：这条用例要看的是"方法本身被服务端怎么处理"，
     * 交给封装客户端只会多一层不确定性。根地址与 client 的 baseUrl 一致，context-path 已包含在内。
     */
    private HttpResponse<String> patch(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(rootUri() + path))
                .method("PATCH", HttpRequest.BodyPublishers.noBody())
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("请求体 Content-Type 不是 JSON 返回 415（原来被兜成 500）")
    void wrongContentTypeReturns415() {
        // 不给 contentType，String body 按 text/plain 发
        EntityExchangeResult<String> response = client.post().uri("/users").body("not json").exchange()
                .expectStatus().isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("\"code\":415");
    }

    @Test
    @DisplayName("不存在的路径返回 404（整改前被兜成 500）")
    void unknownPathReturns404() {
        EntityExchangeResult<String> response = get("/no-such-endpoint", HttpStatus.NOT_FOUND);

        assertThat(response.getResponseBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("请求方法不支持返回 405（整改前被兜成 500）")
    void wrongMethodReturns405() {
        EntityExchangeResult<String> response = client.post().uri("/health").exchange()
                .expectStatus().isEqualTo(HttpStatus.METHOD_NOT_ALLOWED)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("\"code\":405");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info，且不吐磁盘路径")
    void actuatorIsRestricted() {
        EntityExchangeResult<String> health = get("/actuator/health", HttpStatus.OK);
        assertThat(health.getResponseBody()).contains("\"status\":\"UP\"");
        assertThat(health.getResponseBody()).doesNotContain("diskSpace");

        // env 端点未暴露，应当 404
        get("/actuator/env", HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("业务接口的 /health 只回服务标识，不再有假的 components 明细")
    void healthEndpointIsHonest() throws Exception {
        EntityExchangeResult<String> response = get("/health", HttpStatus.OK);
        JsonNode body = objectMapper.readTree(response.getResponseBody());

        assertThat(body.get("data").get("service").asText()).isEqualTo("asura-restful");
        assertThat(body.get("data").has("components")).isFalse();
    }

    @Test
    @DisplayName("multipart 里缺 file 部件返回 400（整改前 500）")
    void uploadWithoutFilePartReturns400() {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("other", "not-a-file");

        EntityExchangeResult<String> response = client.post().uri("/upload")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.BAD_REQUEST)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("缺少文件参数: file");
    }

    @Test
    @DisplayName("金额 3 位小数整条链路回 400，不会落成 9.999 元的订单")
    void threeDecimalAmountRejectedOverHttp() {
        EntityExchangeResult<String> response = client.post().uri("/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("userId", "u-money", "totalAmount", "9.999"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.BAD_REQUEST)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("订单金额最多 12 位整数、2 位小数");
    }

    @Test
    @DisplayName("Accept: application/xml 时 406 也带 JSON body（整改前 Content-Length: 0）")
    void notAcceptableReturns406WithBody() {
        EntityExchangeResult<String> response = client.get().uri("/users")
                .accept(MediaType.APPLICATION_XML)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_ACCEPTABLE)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getResponseBody()).contains("\"code\":406").contains("Accept");
    }

    @Test
    @DisplayName("Accept: application/xml 时 404 仍带 body：状态码对、body 却是空的最难排查")
    void notFoundKeepsBodyUnderXmlAccept() {
        EntityExchangeResult<String> response = client.get().uri("/no-such-endpoint")
                .accept(MediaType.APPLICATION_XML)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_FOUND)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("用户名改成三个空格整条链路回 400（整改前 200，用户名字面变成空格）")
    void blankUsernameRejectedOverHttp() throws Exception {
        EntityExchangeResult<String> created = client.post().uri("/users")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", "blank-check", "email", "blank-check@example.com", "password", "123456"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CREATED)
                .expectBody(String.class).returnResult();
        String id = objectMapper.readTree(created.getResponseBody()).get("data").get("id").asText();

        EntityExchangeResult<String> response = client.put().uri("/users/" + id)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", "   "))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.BAD_REQUEST)
                .expectBody(String.class).returnResult();

        assertThat(response.getResponseBody()).contains("用户名不能全是空白字符");
    }

    @Test
    @DisplayName("未知排序字段整条链路回 400（整改前静默按创建时间排）")
    void unknownSortFieldRejectedOverHttp() {
        EntityExchangeResult<String> response = get("/users?sortBy=password", HttpStatus.BAD_REQUEST);

        assertThat(response.getResponseBody()).contains("不支持的排序字段: password");
    }
}
