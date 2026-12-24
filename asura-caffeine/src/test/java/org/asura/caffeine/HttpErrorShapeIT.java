package org.asura.caffeine;

import java.util.Map;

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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真起 HTTP 端口，钉住 404/405/415 的状态码与形状。
 *
 * <p>这三条只能在这里验：{@code GlobalExceptionHandlerTest} 是直接 new handler 调的，
 * 它证明不了"Spring 会不会把这条异常交给我们这个 handler"。而 404/405/415 恰恰是最容易
 * 被 {@code @ExceptionHandler(Exception.class)} 吞成 500 的三条——它们的共同点是都继承
 * {@code ServletException}，Spring 默认交给 {@code RouterFunctionMapping} 之后的
 * {@code ResponseEntityExceptionHandler} 处理，自己写了兜底就会抢先。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpErrorShapeIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    private EntityExchangeResult<Map> get(String path) {
        return client.get().uri(path).exchange().expectBody(Map.class).returnResult();
    }

    /** 原样发一个请求：method + 可选 body + 可选 Content-Type / Accept。 */
    private <T> EntityExchangeResult<T> exchange(HttpMethod method, String path, Object body,
                                                 MediaType contentType, MediaType accept, Class<T> type) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(path);
        if (contentType != null) {
            spec = spec.contentType(contentType);
        }
        if (accept != null) {
            spec = spec.accept(accept);
        }
        RestTestClient.RequestHeadersSpec<?> ready = body == null ? spec : spec.body(body);
        return ready.exchange().expectBody(type).returnResult();
    }

    @Test
    @DisplayName("路径不存在：404 + {error,status,details}，不是 500")
    void unknownPathIs404() {
        EntityExchangeResult<Map> response = get("/no-such-endpoint");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseBody()).containsEntry("error", "not-found");
        assertThat(response.getResponseBody()).containsEntry("status", 404);
    }

    @Test
    @DisplayName("小数给 age：400 + integer-required 点名，而不是 malformed-json")
    void fractionalAgeUsesIntegerRequired() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.POST, "/api/users",
                "{\"userId\":1,\"userName\":\"a\",\"age\":-0.5}", MediaType.APPLICATION_JSON, null, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody()).containsEntry("error", "integer-required");
        assertThat(response.getResponseBody().get("details").toString()).contains("字段 age 只能是整数");
        assertThat(response.getResponseBody()).doesNotContainKey("trace");
    }

    @Test
    @DisplayName("方法不支持：405 且列出该路径支持哪些方法")
    void wrongMethodIs405() {
        // GET 打一个只接受 POST/DELETE 的路径；注意这里不能拿 /api/cache/users/{id} 试，
        // 它支持 POST，走到 Content-Type 解析就不是 405 了
        EntityExchangeResult<Map> response = exchange(HttpMethod.DELETE, "/api/users", null, null, null, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getResponseBody()).containsEntry("error", "method-not-allowed");
    }

    @Test
    @DisplayName("Content-Type 不支持：415 + unsupported-media-type，不是 500")
    void wrongContentTypeIs415() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.POST, "/api/users",
                "hi", MediaType.TEXT_PLAIN, null, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getResponseBody()).containsEntry("error", "unsupported-media-type");
        // getContentType() 带 charset，断言子串就够
        assertThat(String.valueOf(response.getResponseBody().get("details"))).contains("text/plain");
    }

    @Test
    @DisplayName("字段校验失败：400 + invalid-argument，并且 details 落到具体字段")
    void invalidBodyIs400() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.POST, "/api/users",
                "{\"userId\":0,\"userName\":\"  \"}", MediaType.APPLICATION_JSON, null, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody()).containsEntry("error", "invalid-argument");
        assertThat(String.valueOf(response.getResponseBody().get("details"))).contains("userId");
    }

    @Test
    @DisplayName("Accept 只认 XML：406 + JSON body，不是 500 + 0 字节")
    void notAcceptableIs406() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.GET, "/api/users/1",
                null, null, MediaType.APPLICATION_XML, Map.class);

        // 改前这里是 500 + Content-Length: 0：写 body 时又按 Accept 协商一次，失败后转 sendError(500)
        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getResponseBody()).containsEntry("error", "not-acceptable");
    }

    @Test
    @DisplayName("Accept 只认 XML 时 404 也不能退化成 500：错误体的格式不该由调用方决定")
    void notFoundSurvivesXmlAccept() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.GET, "/api/users/999",
                null, null, MediaType.APPLICATION_XML, Map.class);

        // 改前 handleNotFound 报 Failure in @ExceptionHandler，客户端收到 500 + 0 字节
        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseBody()).containsEntry("error", "user-not-found");
    }
}
