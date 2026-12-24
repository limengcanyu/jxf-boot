package org.asura.tree;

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
 * 真起端口，钉住"错误响应在 Accept 不兼容时也得有 body"。
 *
 * <p>整改前的现象很隐蔽：状态码全对（404/405/415/400），只有 body 是空的。
 * {@code GlobalExceptionHandlerTest} 直接调方法，看得见 DTO，看不见"Spring 把它写出去时又被协商了一次"；
 * 只有走真实 HTTP 才会发现 {@code Content-Length: 0}。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TreeErrorShapeIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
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
    @DisplayName("正常请求：demo 返回三棵根节点的树")
    void demoReturnsForest() {
        EntityExchangeResult<Map[]> response = exchange(HttpMethod.GET, "/api/tree/demo", null, null, null, Map[].class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).hasSize(3);
    }

    @Test
    @DisplayName("路径不存在：404 且 body 是 {error,message}")
    void unknownPathIs404WithBody() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.GET, "/api/tree/nope", null, null, null, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getResponseBody()).containsEntry("error", "not-found");
    }

    @Test
    @DisplayName("Accept: application/xml：406 也带 body，不是一个空响应")
    void notAcceptableHasBody() {
        EntityExchangeResult<String> response = exchange(HttpMethod.GET, "/api/tree/demo",
                null, null, MediaType.APPLICATION_XML, String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getResponseBody()).contains("not-acceptable").contains("Accept");
    }

    @Test
    @DisplayName("DELETE 打到只支持 GET/POST 的路径：405 且带 body，Accept 写 XML 也一样")
    void methodNotAllowedKeepsBodyUnderXmlAccept() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.DELETE, "/api/tree/demo",
                null, null, MediaType.APPLICATION_XML, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getResponseBody()).containsEntry("error", "method-not-allowed");
    }

    @Test
    @DisplayName("坏 JSON + Accept: application/xml：400 仍带 body，不是 500 也不是空")
    void unreadableBodyKeepsBodyUnderXmlAccept() {
        EntityExchangeResult<Map> response = exchange(HttpMethod.POST, "/api/tree/query",
                "{\"nameKeyword\":", MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML, Map.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody()).containsEntry("error", "bad-request");
    }
}
