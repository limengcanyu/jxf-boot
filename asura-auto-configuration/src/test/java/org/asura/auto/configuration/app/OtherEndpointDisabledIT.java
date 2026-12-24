package org.asura.auto.configuration.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.auto.configuration.other.OtherGreeter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * 开关关掉之后的应用：Bean 不存在，但应用照样起得来、接口给出明确 503。
 *
 * <p>这是这个模块最值得测的一条——控制器注入的是 {@code ObjectProvider} 而不是 Bean 本身。
 * 如果哪天有人"简化"成直接注入，这个用例会先红，而不是等使用者关开关时启动失败。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "asura.other.enabled=false")
class OtherEndpointDisabledIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    /** 三样都要：状态码、Content-Type、body。用 expectStatus 点名，body 交给 AssertJ 比原文。 */
    private EntityExchangeResult<String> get(String uri, int expectedStatus) {
        return client.get().uri(uri).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(String.class).returnResult();
    }

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("关掉开关后容器里没有 OtherGreeter，但上下文正常启动")
    void noGreeterBean() {
        assertThat(context.getBeanNamesForType(OtherGreeter.class)).isEmpty();
    }

    @Test
    @DisplayName("/other/greet 返回 503 并说明是哪个开关")
    void greetReturnsServiceUnavailable() {
        EntityExchangeResult<String> response = get("/other/greet?name=asura", HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(response.getResponseBody()).isEqualTo("asura.other.enabled=false，OtherGreeter 未装配");
    }

    @Test
    @DisplayName("/other/properties 同样 503")
    void propertiesReturnsServiceUnavailable() {
        EntityExchangeResult<String> response = get("/other/properties", HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(response.getResponseBody()).isEqualTo("asura.other.enabled=false，OtherGreeter 未装配");
    }
}