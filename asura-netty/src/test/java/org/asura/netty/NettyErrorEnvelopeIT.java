package org.asura.netty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 失败路径的信封形状。
 *
 * <p>客户端端口指向一个没人监听的端口（19099），所以 {@code /netty/send} 必然在"建立连接"这一步失败，
 * 走到控制器的 {@code ExecutionException} 分支 —— 这是不依赖网络环境的确定性 502。
 *
 * <p>这个类存在的理由：接口的成功路径早就有断言，但失败路径一直回的是 Spring 默认体
 * {@code {timestamp,status,error,path}}，控制器里那句"发送失败：xxx"根本到不了调用方。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "netty.server.port=19123",
                // 没有人监听：连接直接被拒，不用等超时，也不会误连到别的进程
                "netty.client.port=19099"
        })
@AutoConfigureTestRestTemplate
class NettyErrorEnvelopeIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("发不出去时是 502，并且带上失败原因，不是 Spring 默认体")
    void sendFailureCarriesReason() {
        ResponseEntity<String> response = rest.getForEntity("/netty/send?name=张三", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody())
                .contains("\"error\":\"bad-gateway\"")
                .contains("发送失败")
                // 默认体的特征字段一个都不该有
                .doesNotContain("\"timestamp\"")
                .doesNotContain("\"path\":");
    }

    @Test
    @DisplayName("路径不存在是 404，同一套信封")
    void notFoundUsesEnvelope() {
        ResponseEntity<String> response = rest.getForEntity("/netty/not-exists", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody())
                .contains("\"error\":\"not-found\"")
                .contains("资源不存在：/netty/not-exists")
                .doesNotContain("\"timestamp\"");
    }

    @Test
    @DisplayName("方法不对是 405，并且列出该路径支持哪些方法")
    void methodNotAllowedUsesEnvelope() {
        ResponseEntity<String> response = rest.exchange("/netty/send", HttpMethod.POST, HttpEntity.EMPTY, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody())
                .contains("\"error\":\"method-not-allowed\"")
                .contains("GET")
                .doesNotContain("\"timestamp\"");
    }
}
