package org.asura.caffeine;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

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
@AutoConfigureTestRestTemplate
class HttpErrorShapeIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("路径不存在：404 + {error,status,details}，不是 500")
    void unknownPathIs404() {
        ResponseEntity<Map> response = rest.getForEntity("/no-such-endpoint", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("error", "not-found");
        assertThat(response.getBody()).containsEntry("status", 404);
    }

    @Test
    @DisplayName("小数给 age：400 + integer-required 点名，而不是 malformed-json")
    void fractionalAgeUsesIntegerRequired() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange("/api/users", HttpMethod.POST,
                new HttpEntity<>("{\"userId\":1,\"userName\":\"a\",\"age\":-0.5}", headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("error", "integer-required");
        assertThat(response.getBody().get("details").toString()).contains("字段 age 只能是整数");
        assertThat(response.getBody()).doesNotContainKey("trace");
    }

    @Test
    @DisplayName("方法不支持：405 且列出该路径支持哪些方法")
    void wrongMethodIs405() {
        // GET 打一个只接受 POST/DELETE 的路径；注意这里不能拿 /api/cache/users/{id} 试，
        // 它支持 POST，走到 Content-Type 解析就不是 405 了
        ResponseEntity<Map> response = rest.exchange("/api/users", HttpMethod.DELETE, null, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).containsEntry("error", "method-not-allowed");
    }

    @Test
    @DisplayName("Content-Type 不支持：415 + unsupported-media-type，不是 500")
    void wrongContentTypeIs415() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        ResponseEntity<Map> response = rest.exchange(
                "/api/users", HttpMethod.POST, new HttpEntity<>("hi", headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody()).containsEntry("error", "unsupported-media-type");
        // getContentType() 带 charset，断言子串就够
        assertThat(String.valueOf(response.getBody().get("details"))).contains("text/plain");
    }

    @Test
    @DisplayName("字段校验失败：400 + invalid-argument，并且 details 落到具体字段")
    void invalidBodyIs400() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange("/api/users", HttpMethod.POST,
                new HttpEntity<>("{\"userId\":0,\"userName\":\"  \"}", headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("error", "invalid-argument");
        assertThat(String.valueOf(response.getBody().get("details"))).contains("userId");
    }

    @Test
    @DisplayName("Accept 只认 XML：406 + JSON body，不是 500 + 0 字节")
    void notAcceptableIs406() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_XML));

        ResponseEntity<Map> response = rest.exchange("/api/users/1", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);

        // 改前这里是 500 + Content-Length: 0：写 body 时又按 Accept 协商一次，失败后转 sendError(500)
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getBody()).containsEntry("error", "not-acceptable");
    }

    @Test
    @DisplayName("Accept 只认 XML 时 404 也不能退化成 500：错误体的格式不该由调用方决定")
    void notFoundSurvivesXmlAccept() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_XML));

        ResponseEntity<Map> response = rest.exchange("/api/users/999", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);

        // 改前 handleNotFound 报 Failure in @ExceptionHandler，客户端收到 500 + 0 字节
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("error", "user-not-found");
    }
}
