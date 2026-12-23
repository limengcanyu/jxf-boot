package org.asura.restful;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.util.Map;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端集成测试：真起 Tomcat（8141，context-path /api），走真实 HTTP。
 *
 * <p>只测 MockMvc 测不到的东西——OpenAPI 文档生成、Jackson 的实际序列化格式、
 * 全局异常出口的 HTTP 状态码。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class AsuraRestfulIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("OpenAPI 文档能生成（整改前 /v3/api-docs 500：NoSuchMethodError getGroupConfigs）")
    void apiDocsIsAvailable() throws Exception {
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode doc = objectMapper.readTree(response.getBody());
        assertThat(doc.get("openapi").asText()).startsWith("3.");
        // users / orders / health 三组均已注册
        assertThat(doc.get("paths").toString()).contains("/users").contains("/orders").contains("/health");
        assertThat(doc.get("info").get("title").asText()).isEqualTo("Asura RESTful API");
    }

    @Test
    @DisplayName("swagger-ui 静态页可访问")
    void swaggerUiIsAvailable() {
        ResponseEntity<String> response = restTemplate.getForEntity("/swagger-ui/index.html", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("分页越界返回 200 + 空列表（整改前 500）")
    void pageOutOfRangeDoesNotFail() {
        ResponseEntity<String> response =
                restTemplate.getForEntity("/users?page=999&size=10", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"data\":[]");
    }

    @Test
    @DisplayName("LocalDateTime 按 yyyy-MM-dd HH:mm:ss 输出（整改前是 ISO 带 T 和小数秒）")
    void dateTimeIsFormatted() throws Exception {
        // TestRestTemplate 拿 String 当 body 会以 text/plain 发出去，服务端 `@RequestBody` 拿不到，
        // 必须显式给 Content-Type
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        restTemplate.postForEntity("/users",
                new HttpEntity<>("{\"username\":\"ituser\",\"email\":\"it@example.com\",\"password\":\"password123\"}",
                        headers),
                String.class);

        ResponseEntity<String> response = restTemplate.getForEntity("/users?page=1&size=10", String.class);
        JsonNode createdAt = objectMapper.readTree(response.getBody())
                .get("data").get("data").get(0).get("createdAt");

        assertThat(createdAt.asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("page=0 / size=101 被参数校验拦成 400（不能落到兜底分支变 500）")
    void invalidPagingParamsReturn400() {
        ResponseEntity<String> pageZero = restTemplate.getForEntity("/users?page=0", String.class);
        assertThat(pageZero.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pageZero.getBody()).contains("\"code\":400");

        ResponseEntity<String> sizeTooBig = restTemplate.getForEntity("/users?size=101", String.class);
        assertThat(sizeTooBig.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(sizeTooBig.getBody()).contains("\"code\":400");
    }

    @Test
    @DisplayName("参数越界的错误 key 就是参数名，不带方法名前缀")
    void invalidPagingParamsAreKeyedByParameterName() {
        // 控制器上有 @Validated，越界由 Hibernate Validator 的 AOP 拦下，propertyPath 是「方法名.参数名」。
        // 改前实测 data 里是 {"listUsers.page":"最小不能小于1"}，而另一条校验路径给的是 "page"——
        // 前端按字段名取不到消息，只能正则匹配。
        ResponseEntity<String> pageZero = restTemplate.getForEntity("/users?page=0", String.class);
        assertThat(pageZero.getBody()).contains("\"page\":").doesNotContain("listUsers.page");

        ResponseEntity<String> sizeTooBig = restTemplate.getForEntity("/users?size=101", String.class);
        assertThat(sizeTooBig.getBody()).contains("\"size\":").doesNotContain("listUsers.size");
    }

    @Test
    @DisplayName("订单状态非法流转回 400；status 传空串也不能炸成 500")
    void illegalOrderTransitionReturns400() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> created = restTemplate.postForEntity("/orders",
                new HttpEntity<>("{\"userId\":\"u1\",\"totalAmount\":10.00}", headers), String.class);
        String id = objectMapper.readTree(created.getBody()).get("data").get("id").asText();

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
     * TestRestTemplate 默认的 SimpleClientHttpRequestFactory 不支持 PATCH，
     * 这里用 JDK 的 HttpClient；根地址从 TestRestTemplate 取，context-path 已包含在内。
     */
    private HttpResponse<String> patch(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(restTemplate.getRootUri() + path))
                .method("PATCH", HttpRequest.BodyPublishers.noBody())
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("请求体 Content-Type 不是 JSON 返回 415（原来被兜成 500）")
    void wrongContentTypeReturns415() {
        ResponseEntity<String> response = restTemplate.postForEntity("/users", "not json", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody()).contains("\"code\":415");
    }

    @Test
    @DisplayName("不存在的路径返回 404（整改前被兜成 500）")
    void unknownPathReturns404() {
        ResponseEntity<String> response = restTemplate.getForEntity("/no-such-endpoint", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("请求方法不支持返回 405（整改前被兜成 500）")
    void wrongMethodReturns405() {
        ResponseEntity<String> response = restTemplate.postForEntity("/health", null, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).contains("\"code\":405");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info，且不吐磁盘路径")
    void actuatorIsRestricted() {
        ResponseEntity<String> health = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
        assertThat(health.getBody()).doesNotContain("diskSpace");

        // env 端点未暴露，应当 404
        ResponseEntity<String> env = restTemplate.getForEntity("/actuator/env", String.class);
        assertThat(env.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("业务接口的 /health 只回服务标识，不再有假的 components 明细")
    void healthEndpointIsHonest() {
        ResponseEntity<String> response = restTemplate.getForEntity("/health", String.class);
        JsonNode body = objectMapper.readTree(response.getBody());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(body.get("data").get("service").asText()).isEqualTo("asura-restful");
        assertThat(body.get("data").has("components")).isFalse();
    }

    @Test
    @DisplayName("multipart 里缺 file 部件返回 400（整改前 500）")
    void uploadWithoutFilePartReturns400() {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("other", "not-a-file");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/upload", new HttpEntity<>(form, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("缺少文件参数: file");
    }

    @Test
    @DisplayName("金额 3 位小数整条链路回 400，不会落成 9.999 元的订单")
    void threeDecimalAmountRejectedOverHttp() {
        ResponseEntity<String> response = restTemplate.postForEntity("/orders",
                Map.of("userId", "u-money", "totalAmount", "9.999"), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("订单金额最多 12 位整数、2 位小数");
    }

    @Test
    @DisplayName("Accept: application/xml 时 406 也带 JSON body（整改前 Content-Length: 0）")
    void notAcceptableReturns406WithBody() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        ResponseEntity<String> response = restTemplate.exchange("/users", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).contains("\"code\":406").contains("Accept");
    }

    @Test
    @DisplayName("Accept: application/xml 时 404 仍带 body：状态码对、body 却是空的最难排查")
    void notFoundKeepsBodyUnderXmlAccept() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        ResponseEntity<String> response = restTemplate.exchange("/no-such-endpoint", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("用户名改成三个空格整条链路回 400（整改前 200，用户名字面变成空格）")
    void blankUsernameRejectedOverHttp() throws Exception {
        ResponseEntity<String> created = restTemplate.postForEntity("/users",
                Map.of("username", "blank-check", "email", "blank-check@example.com", "password", "123456"),
                String.class);
        String id = objectMapper.readTree(created.getBody()).get("data").get("id").asText();

        ResponseEntity<String> response = restTemplate.exchange("/users/" + id, HttpMethod.PUT,
                new HttpEntity<>(Map.of("username", "   "), jsonHeaders()), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("用户名不能全是空白字符");
    }

    @Test
    @DisplayName("未知排序字段整条链路回 400（整改前静默按创建时间排）")
    void unknownSortFieldRejectedOverHttp() {
        ResponseEntity<String> response = restTemplate.getForEntity("/users?sortBy=password", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("不支持的排序字段: password");
    }

    private static HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
