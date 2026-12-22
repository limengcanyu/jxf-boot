package org.asura.knife4j;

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