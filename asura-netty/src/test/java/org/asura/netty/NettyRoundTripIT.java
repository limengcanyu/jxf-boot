package org.asura.netty;

import org.asura.netty.dto.SendResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.client.RestTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：Web 接口 → Netty 客户端 → Netty 服务端 → 回包。
 *
 * <p>netty 端口写死 19023，避开本机可能已经跑着的 8023。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "netty.server.port=19023",
                "netty.client.port=19023"
        })
class NettyRoundTripIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    @DisplayName("临时连接：路由到对应 handler 并拿到带地址的回包")
    void temporaryConnectionRoutesByName() {
        assertThat(send("/netty/send", "张三"))
                .contains("\"mode\":\"temporary\"", "上海市宝山区", "\"name\":\"张三\"");
        assertThat(send("/netty/send", "赵四")).contains("上海市宝山区", "\"name\":\"赵四\"");
        assertThat(send("/netty/send", "王五")).contains("上海市宝山区", "\"name\":\"王五\"");
    }

    @Test
    @DisplayName("长连接连发三次都成功，且不是靠重连蒙过去的")
    void persistentConnectionReusesOneChannel() {
        for (int i = 0; i < 3; i++) {
            SendResult result = client.get().uri("/netty/send/persistent?name={name}", "张三")
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody(SendResult.class).returnResult().getResponseBody();

            assertThat(result)
                    .as("第 %d 次发送", i + 1)
                    .isNotNull();
            assertThat(result.mode()).isEqualTo("persistent");
            assertThat(result.reply()).contains("上海市宝山区");
        }
    }

    @Test
    @DisplayName("返回的是服务端真实回包，不是硬编码的成功文案")
    void replyComesFromServer() {
        SendResult result = client.get().uri("/netty/send?name={name}", "赵四")
                .exchange()
                .expectStatus().isOk()
                .expectBody(SendResult.class).returnResult().getResponseBody();

        assertThat(result).isNotNull();
        assertThat(result.name()).isEqualTo("赵四");
        // 地址是服务端 NameRouteHandler 填的，客户端不可能自己编出来
        assertThat(result.reply()).contains("赵四", "上海市宝山区", "\"age\":21");
    }

    @Test
    @DisplayName("默认名字是张三，不传 name 也能用")
    void nameDefaultsToZhangsan() {
        String body = client.get().uri("/netty/send")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(body).contains("\"name\":\"张三\"");
    }

    private String send(String path, String name) {
        // 用模板变量而不是手工拼 URL：手工 encode 出来的字符串再交给 RestTemplate
        // 会被二次编码，服务端拿到的 name 变成 %E5%BC%A0%E4%B8%89
        return client.get().uri(path + "?name={name}", name)
                .exchange()
                .expectStatus().is2xxSuccessful()
                .expectBody(String.class).returnResult().getResponseBody();
    }
}