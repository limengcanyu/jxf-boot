package org.asura.skywalking;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：真起 Tomcat（8175），走真实 HTTP。
 *
 * <p>只测 MockMvc 测不到的东西：`X-Trace-Id` 头的真实值、actuator 的暴露面、
 * api-docs 能不能生成、以及**没有 agent 时埋点是否真的不拖累应用**。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AsuraSkywalkingIT {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    private EntityExchangeResult<String> get(String path) {
        return client.get().uri(path).exchange().expectBody(String.class).returnResult();
    }

    private EntityExchangeResult<String> post(String path, String json) {
        RestTestClient.RequestBodySpec spec = client.post().uri(path);
        return (json == null ? spec : spec.contentType(MediaType.APPLICATION_JSON).body(json))
                .exchange().expectBody(String.class).returnResult();
    }

    @Test
    @DisplayName("/api/trace 能自报链路状态，未挂 agent 时不冒充已埋点")
    void traceEndpointReportsStatus() throws Exception {
        EntityExchangeResult<String> response = get("/api/trace");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        JsonNode data = objectMapper.readTree(response.getResponseBody()).get("data");
        assertThat(data.get("tracing").asText()).isEqualTo("AGENT_MISSING");
        assertThat(data.get("traceId").asText()).isEqualTo("N/A");
        assertThat(data.get("spanId").asInt()).isEqualTo(-1);
    }

    @Test
    @DisplayName("每个响应都带 X-Trace-Id，值不是空串也不是 Ignored_Trace")
    void everyResponseCarriesTraceId() {
        for (String path : new String[]{"/api/health", "/api/trace", "/api/users", "/no-such-path"}) {
            EntityExchangeResult<String> response = get(path);
            String header = response.getResponseHeaders().getFirst("X-Trace-Id");
            assertThat(header)
                    .as("路径 %s 的 X-Trace-Id", path)
                    .isNotNull()
                    .isNotBlank()
                    .isNotEqualTo("Ignored_Trace");
        }
    }

    @Test
    @DisplayName("OpenAPI 文档能生成，三组接口都在")
    void apiDocsIsAvailable() throws Exception {
        EntityExchangeResult<String> response = get("/v3/api-docs");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        JsonNode doc = objectMapper.readTree(response.getResponseBody());
        assertThat(doc.get("openapi").asText()).startsWith("3.");
        assertThat(doc.get("paths").toString())
                .contains("/api/users")
                .contains("/api/trace");
    }

    @Test
    @DisplayName("不存在的路径是 404，不是 500")
    void unknownPathIsNotFound() {
        EntityExchangeResult<String> response = get("/no-such-path");
        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("请求方法不支持是 405")
    void wrongMethodIsNotAllowed() {
        EntityExchangeResult<String> response = post("/api/trace", null);
        assertThat(response.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getResponseBody()).contains("\"code\":405");
    }

    @Test
    @DisplayName("分页越界 200 + 空列表；分页参数非法 400")
    void pagingBoundaries() {
        EntityExchangeResult<String> beyond = get("/api/users?pageNum=999&pageSize=10");
        assertThat(beyond.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(beyond.getResponseBody()).contains("\"data\":[]");

        EntityExchangeResult<String> zeroPage = get("/api/users?pageNum=0");
        assertThat(zeroPage.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        EntityExchangeResult<String> zeroSize = get("/api/users?pageSize=0");
        assertThat(zeroSize.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("创建用户后日期是 yyyy-MM-dd HH:mm:ss，不是 ISO 带 T")
    void dateTimeIsFormatted() throws Exception {
        EntityExchangeResult<String> created = post("/api/users",
                "{\"username\":\"ituser\",\"email\":\"it-" + System.nanoTime() + "@example.com\"}");

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        JsonNode data = objectMapper.readTree(created.getResponseBody()).get("data");
        assertThat(data.get("createdAt").asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info")
    void actuatorIsRestricted() {
        assertThat(get("/actuator/health").getStatus())
                .isEqualTo(HttpStatus.OK);
        assertThat(get("/actuator/env").getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("没有 agent 时异步接口照常返回，不因埋点缺失而失败")
    void asyncWorksWithoutAgent() {
        EntityExchangeResult<String> response = get("/api/users/async");
        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).contains("asura");
    }
}