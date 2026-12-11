package org.asura.skywalking;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
@AutoConfigureTestRestTemplate
class AsuraSkywalkingIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("/api/trace 能自报链路状态，未挂 agent 时不冒充已埋点")
    void traceEndpointReportsStatus() throws Exception {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/trace", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode data = objectMapper.readTree(response.getBody()).get("data");
        assertThat(data.get("tracing").asText()).isEqualTo("AGENT_MISSING");
        assertThat(data.get("traceId").asText()).isEqualTo("N/A");
        assertThat(data.get("spanId").asInt()).isEqualTo(-1);
    }

    @Test
    @DisplayName("每个响应都带 X-Trace-Id，值不是空串也不是 Ignored_Trace")
    void everyResponseCarriesTraceId() {
        for (String path : new String[]{"/api/health", "/api/trace", "/api/users", "/no-such-path"}) {
            ResponseEntity<String> response = restTemplate.getForEntity(path, String.class);
            String header = response.getHeaders().getFirst("X-Trace-Id");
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
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode doc = objectMapper.readTree(response.getBody());
        assertThat(doc.get("openapi").asText()).startsWith("3.");
        assertThat(doc.get("paths").toString())
                .contains("/api/users")
                .contains("/api/trace");
    }

    @Test
    @DisplayName("不存在的路径是 404，不是 500")
    void unknownPathIsNotFound() {
        ResponseEntity<String> response = restTemplate.getForEntity("/no-such-path", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":404");
    }

    @Test
    @DisplayName("请求方法不支持是 405")
    void wrongMethodIsNotAllowed() {
        ResponseEntity<String> response = restTemplate.postForEntity("/api/trace", null, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).contains("\"code\":405");
    }

    @Test
    @DisplayName("分页越界 200 + 空列表；分页参数非法 400")
    void pagingBoundaries() {
        ResponseEntity<String> beyond = restTemplate.getForEntity("/api/users?pageNum=999&pageSize=10", String.class);
        assertThat(beyond.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(beyond.getBody()).contains("\"data\":[]");

        ResponseEntity<String> zeroPage = restTemplate.getForEntity("/api/users?pageNum=0", String.class);
        assertThat(zeroPage.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> zeroSize = restTemplate.getForEntity("/api/users?pageSize=0", String.class);
        assertThat(zeroSize.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("创建用户后日期是 yyyy-MM-dd HH:mm:ss，不是 ISO 带 T")
    void dateTimeIsFormatted() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> created = restTemplate.exchange("/api/users", HttpMethod.POST,
                new HttpEntity<>("{\"username\":\"ituser\",\"email\":\"it-" + System.nanoTime() + "@example.com\"}", headers),
                String.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode data = objectMapper.readTree(created.getBody()).get("data");
        assertThat(data.get("createdAt").asText()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info")
    void actuatorIsRestricted() {
        assertThat(restTemplate.getForEntity("/actuator/health", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/actuator/env", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("没有 agent 时异步接口照常返回，不因埋点缺失而失败")
    void asyncWorksWithoutAgent() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/users/async", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("asura");
    }
}