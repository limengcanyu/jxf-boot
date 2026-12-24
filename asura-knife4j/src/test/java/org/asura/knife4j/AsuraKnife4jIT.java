package org.asura.knife4j;

import java.util.Iterator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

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
class AsuraKnife4jIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    /** 取字符串体：文档 JSON / HTML / 错误信封都是文本。 */
    private EntityExchangeResult<String> call(HttpMethod method, String path, MediaType accept) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(path);
        if (accept != null) {
            spec = spec.accept(accept);
        }
        return spec.exchange().expectBody(String.class).returnResult();
    }

    private String text(String path) {
        return call(HttpMethod.GET, path, null).getResponseBody();
    }

    @Test
    @DisplayName("api-docs 真的能生成，不是 500")
    void apiDocsGenerated() {
        EntityExchangeResult<String> response = call(HttpMethod.GET, "/v3/api-docs", null);
        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody())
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
        EntityExchangeResult<String> response = call(HttpMethod.GET, "/v3/api-docs/swagger-config", null);
        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).contains("/v3/api-docs");
    }

    @Test
    @DisplayName("knife4j 的 doc.html 与 webjars 静态资源都能取到")
    void knife4jUiServed() {
        EntityExchangeResult<String> page = call(HttpMethod.GET, "/doc.html", null);
        assertThat(page.getStatus()).isEqualTo(HttpStatus.OK);
        // 5.0 把 UI 从 Vue2 重写成 Next.js：入口还是 doc.html，但资源全在 webjars/knife4j/5/_next/ 下，
        // 老的 webjars/js/app.xxx.js 已经不存在了
        assertThat(page.getResponseBody())
                .contains("webjars/knife4j/5/_next/static")
                .contains("<title>Knife4j</title>");
    }

    @Test
    @DisplayName("同一路径四个 method 在真容器里各自独立")
    void fourMethodsOnSamePath() {
        assertThat(text("/api/methods/profile")).contains("GET");
        assertThat(client.post().uri("/api/methods/profile").exchange()
                .expectBody(String.class).returnResult().getResponseBody()).contains("POST");
        assertThat(text2(HttpMethod.PUT)).contains("PUT");
        assertThat(text2(HttpMethod.DELETE)).contains("DELETE");
    }

    @Test
    @DisplayName("缺请求头是 400 带信封，不是 500")
    void missingHeaderIsBadRequest() {
        EntityExchangeResult<String> response = call(HttpMethod.GET, "/api/test/header", null);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody()).contains("缺少请求头: X-Client-Id");
    }

    @Test
    @DisplayName("Accept 满足不了时是 406，而且响应体不是空的")
    void notAcceptableStillHasBody() {
        // MockMvc 里 406 的写出路径与真容器不同，这条必须在真端口上验
        EntityExchangeResult<String> response = call(HttpMethod.GET, "/api/methods/profile", MediaType.TEXT_PLAIN);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getResponseBody()).contains("Accept 无法满足");
    }

    @Test
    @DisplayName("404 文案里的路径带前导斜杠")
    void notFoundMessageCarriesLeadingSlash() {
        EntityExchangeResult<String> response = call(HttpMethod.GET, "/api/not-exists", null);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseBody()).contains("接口不存在: /api/not-exists");
    }

    @Test
    @DisplayName("actuator 只暴露 health/info")
    void actuatorTightened() {
        assertThat(call(HttpMethod.GET, "/actuator/health", null).getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(call(HttpMethod.GET, "/actuator/env", null).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private JsonNode readDocs() {
        return JsonMapper.builder().build().readTree(text("/v3/api-docs"));
    }

    /** 同一路径换 method 取文本体。 */
    private String text2(HttpMethod method) {
        return call(method, "/api/methods/profile", null).getResponseBody();
    }

    @Test
    @DisplayName("doc.html 里引用的 JS 能取到，UI 不是空壳")
    void docHtmlResourcesReachable() {
        String html = text("/doc.html");
        assertThat(html).isNotNull();
        // Next.js 的入口 chunk 名带内容哈希，从 HTML 里现抓一个再回取
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(webjars/knife4j/5/_next/static/chunks/webpack-[a-z0-9]+\\.js)").matcher(html);
        assertThat(matcher.find()).as("doc.html 里应有 Next.js 入口 chunk").isTrue();
        EntityExchangeResult<String> js = call(HttpMethod.GET, "/" + matcher.group(1), null);
        assertThat(js.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(js.getResponseBody()).isNotBlank();
    }
}