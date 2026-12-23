package org.asura.netty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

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
class NettyErrorEnvelopeIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    @DisplayName("发不出去时是 502，并且带上失败原因，不是 Spring 默认体")
    void sendFailureCarriesReason() {
        String body = client.get().uri("/netty/send?name={name}", "张三")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.BAD_GATEWAY)
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(body)
                .contains("\"error\":\"bad-gateway\"")
                .contains("发送失败")
                // 默认体的特征字段一个都不该有
                .doesNotContain("\"timestamp\"")
                .doesNotContain("\"path\":");
    }

    @Test
    @DisplayName("路径不存在是 404，同一套信封")
    void notFoundUsesEnvelope() {
        String body = client.get().uri("/netty/not-exists")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_FOUND)
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(body)
                .contains("\"error\":\"not-found\"")
                .contains("资源不存在：/netty/not-exists")
                .doesNotContain("\"timestamp\"");
    }

    @Test
    @DisplayName("方法不对是 405，并且列出该路径支持哪些方法")
    void methodNotAllowedUsesEnvelope() {
        String body = client.method(HttpMethod.POST).uri("/netty/send")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.METHOD_NOT_ALLOWED)
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(body)
                .contains("\"error\":\"method-not-allowed\"")
                .contains("GET")
                .doesNotContain("\"timestamp\"");
    }
}
