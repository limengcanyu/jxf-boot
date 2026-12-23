package org.asura.code.executor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 默认部署（{@code enabled=false}）下执行接口必须是"不存在"。
 *
 * <p>原先 {@code @ConditionalOnProperty} 缺失，两个接口默认就挂在公网上，等于开放远程代码执行。
 * 关掉之后路径没有映射，Spring 抛 {@code NoResourceFoundException}——
 * 这一条顺手验证兜底异常处理器没把它吞成 500。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("执行接口：默认关闭")
class ExecuteDisabledIT {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP =
            new ParameterizedTypeReference<>() {
            };

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    @DisplayName("默认配置下 /code 返回 404")
    void codeEndpointAbsent() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("javaCode", "public class A { }");

        Map<String, Object> body = client.post().uri("/api/java/execute/code")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .expectStatus().isEqualTo(404)
                .expectBody(MAP).returnResult().getResponseBody();

        assertThat(body.get("code")).isEqualTo(404);
        assertThat(body.get("msg").toString()).contains("未开启");
    }

    @Test
    @DisplayName("关闭时健康检查仍然可用，开关不影响应用启动")
    void healthStillUp() {
        Map<String, Object> body = client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isEqualTo(200)
                .expectBody(MAP).returnResult().getResponseBody();

        assertThat(body.get("status")).isEqualTo("UP");
    }
}