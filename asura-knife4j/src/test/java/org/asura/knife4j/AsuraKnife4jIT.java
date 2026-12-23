package org.asura.knife4j;

import java.util.Iterator;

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
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真启动的端到端检查：OpenAPI 文档、knife4j 的 UI 静态资源、同 url 多 method。
 *
 * <p>用 {@code RANDOM_PORT} 而不是 MockMvc，是因为两类问题只在真容器里出现：
 * 静态资源（{@code /doc.html}、{@code /webjars/**}）的映射，以及文档端点在真实请求下
 * 是否会在序列化阶段再去触发一次 knife4j 的增强逻辑。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class AsuraKnife4jIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @DisplayName("api-docs 真的能生成，不是 500")
    void apiDocsGenerated() {
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("\"openapi\"")
                .contains("asura-knife4j OpenAPI 示例")
                .contains("/api/methods/profile");
    }

    @Test
    @DisplayName("servers 用相对地址，写死 localhost:端口 换个访问方式就是错的")
    void serversIsRelative() throws Exception {
        // 原来 servers.url = "http://localhost:" + server.port + contextPath。
        // 只要不是"本机开着 8177 直接访问"这一种情况，文档里的"试一试"就打到别处：
        // 局域网里同事打开是 http://localhost:8177（他自己的机器），
        // 反代/HTTPS 域名下是混合内容被浏览器拦掉，server.port=0（随机端口）时甚至写进 http://localhost:0。
        // OpenAPI 允许 servers[].url 是相对地址，Swagger UI 会按"文档所在页面"解析。
        JsonNode servers = readDocs().path("servers");

        assertThat(servers).hasSize(1);
        assertThat(servers.get(0).path("url").asText()).isEqualTo("/");
    }

    @Test
    @DisplayName("文档里的响应内容类型是 application/json，不是 */*")
    void responsesDeclareJsonContentType() throws Exception {
        // 控制器不加 produces 时 springdoc 统一写成 "*/*"，等于告诉调用方"回什么都可能"：
        // 生成客户端会退化成字符串、文档里的示例值也不渲染。实现只回 JSON，文档就该这么写。
        JsonNode paths = readDocs().path("paths");
        int checked = 0;
        for (JsonNode path : paths) {
            for (JsonNode operation : path) {
                for (JsonNode response : operation.path("responses")) {
                    for (Iterator<String> it = response.path("content").propertyNames().iterator(); it.hasNext(); ) {
                        assertThat(it.next()).as("响应内容类型").isEqualTo(MediaType.APPLICATION_JSON_VALUE);
                        checked++;
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(0);
    }

    @Test
    @DisplayName("swagger-config 指向 api-docs")
    void swaggerConfig() {
        ResponseEntity<String> response = restTemplate.getForEntity("/v3/api-docs/swagger-config", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("/v3/api-docs");
    }

    @Test
    @DisplayName("knife4j 的 doc.html 与 webjars 静态资源都能取到")
    void knife4jUiServed() {
        ResponseEntity<String> page = restTemplate.getForEntity("/doc.html", String.class);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("webjars/js/app");
    }

    @Test
    @DisplayName("同一路径四个 method 在真容器里各自独立")
    void fourMethodsOnSamePath() {
        assertThat(restTemplate.getForObject("/api/methods/profile", String.class)).contains("GET");
        assertThat(restTemplate.postForObject("/api/methods/profile", null, String.class)).contains("POST");
        assertThat(restTemplate.exchange("/api/methods/profile", org.springframework.http.HttpMethod.PUT,
                null, String.class).getBody()).contains("PUT");
        assertThat(restTemplate.exchange("/api/methods/profile", org.springframework.http.HttpMethod.DELETE,
                null, String.class).getBody()).contains("DELETE");
    }

    @Test
    @DisplayName("缺请求头是 400 带信封，不是 500")
    void missingHeaderIsBadRequest() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/test/header", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("缺少请求头: X-Client-Id");
    }

    @Test
    @DisplayName("Accept 满足不了时是 406，而且响应体不是空的")
    void notAcceptableStillHasBody() {
        // MockMvc 里 406 的写出路径与真容器不同，这条必须在真端口上验
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.TEXT_PLAIN));
        ResponseEntity<String> response = restTemplate.exchange(
                "/api/methods/profile", HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).contains("Accept 无法满足");
    }

    @Test
    @DisplayName("404 文案里的路径带前导斜杠")
    void notFoundMessageCarriesLeadingSlash() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/not-exists", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("接口不存在: /api/not-exists");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info")
    void actuatorTightened() {
        assertThat(restTemplate.getForEntity("/actuator/health", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/actuator/env", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    private JsonNode readDocs() {
        String body = restTemplate.getForObject("/v3/api-docs", String.class);
        return JsonMapper.builder().build().readTree(body);
    }

    @Test
    @DisplayName("doc.html 里引用的 JS 能取到，UI 不是空壳")
    void docHtmlResourcesReachable() {
        String html = restTemplate.getForObject("/doc.html", String.class);
        assertThat(html).isNotNull();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(webjars/js/app\\.[a-z0-9]+\\.js)").matcher(html);
        assertThat(matcher.find()).isTrue();
        ResponseEntity<String> js = restTemplate.getForEntity("/" + matcher.group(1), String.class);
        assertThat(js.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(js.getBody()).isNotBlank();
    }
}