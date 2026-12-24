package org.asura.netty;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.RestTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 504 的响应体：超时说明必须到得了调用方。
 *
 * <p>单独一个类是因为它需要"客户端能连上服务端"的配置（端口一致），
 * 而 {@link NettyErrorEnvelopeIT} 要的是"连不上"（端口没人监听）。两类配置不能共用一个上下文。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "netty.server.port=19124",
                "netty.client.port=19124"
        })
class NettyTimeoutEnvelopeIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    @DisplayName("服务端丢弃消息时是 504，并告诉调用方该去查什么")
    void replyTimeoutCarriesActionableReason() {
        // name 是一个空格：能通过 @RequestParam（非空），但服务端 JsonMessageDecoder 判定 name 全空白后丢弃，
        // 于是客户端必然等满 3 秒超时 —— 不依赖网络环境的确定性 504
        // 必须用模板占位符：直接把 "%20" 拼进 URL 会被再编码成 %2520，
        // 服务端拿到的是字面量 "%20"（非空白），兜底 handler 立刻回 200，这条用例就假绿了
        String body = client.get().uri("/netty/send?name={name}", " ")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.GATEWAY_TIMEOUT)
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(body)
                .contains("\"error\":\"gateway-timeout\"")
                .contains("3 秒内没有回包")
                .doesNotContain("\"timestamp\"");
    }
}
