package org.asura.tree;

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
 * 真起端口，钉住"错误响应在 Accept 不兼容时也得有 body"。
 *
 * <p>整改前的现象很隐蔽：状态码全对（404/405/415/400），只有 body 是空的。
 * {@code GlobalExceptionHandlerTest} 直接调方法，看得见 DTO，看不见"Spring 把它写出去时又被协商了一次"；
 * 只有走真实 HTTP 才会发现 {@code Content-Length: 0}。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class TreeErrorShapeIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("正常请求：demo 返回三棵根节点的树")
    void demoReturnsForest() {
        ResponseEntity<Map[]> response = rest.getForEntity("/api/tree/demo", Map[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(3);
    }

    @Test
    @DisplayName("路径不存在：404 且 body 是 {error,message}")
    void unknownPathIs404WithBody() {
        ResponseEntity<Map> response = rest.getForEntity("/api/tree/nope", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).containsEntry("error", "not-found");
    }

    @Test
    @DisplayName("Accept: application/xml：406 也带 body，不是一个空响应")
    void notAcceptableHasBody() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        ResponseEntity<String> response = rest.exchange("/api/tree/demo", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).contains("not-acceptable").contains("Accept");
    }

    @Test
    @DisplayName("DELETE 打到只支持 GET/POST 的路径：405 且带 body，Accept 写 XML 也一样")
    void methodNotAllowedKeepsBodyUnderXmlAccept() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        ResponseEntity<Map> response = rest.exchange("/api/tree/demo", HttpMethod.DELETE,
                new HttpEntity<>(headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).containsEntry("error", "method-not-allowed");
    }

    @Test
    @DisplayName("坏 JSON + Accept: application/xml：400 仍带 body，不是 500 也不是空")
    void unreadableBodyKeepsBodyUnderXmlAccept() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        ResponseEntity<Map> response = rest.exchange("/api/tree/query", HttpMethod.POST,
                new HttpEntity<>("{\"nameKeyword\":", headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("error", "bad-request");
    }
}
