package org.asura.auto.configuration.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.auto.configuration.other.OtherGreeter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * 真起应用走 HTTP：自动配置在"完整应用"里是否生效。
 *
 * <p>上下文级的 `ApplicationContextRunner` 测试只能证明自动配置类自己没问题；
 * 这里的区别是启动类只扫描 {@code app} 包，{@code other} 包完全在扫描范围之外——
 * 请求能拿到问候语，就说明装配确实来自 {@code AutoConfiguration.imports}。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class OtherEndpointIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("Bean 来自自动配置：它没有 @Component，也在组件扫描范围之外")
    void greeterComesFromAutoConfiguration() {
        assertThat(context.getBeanNamesForType(OtherGreeter.class)).hasSize(1);
        assertThat(OtherGreeter.class.getAnnotations()).isEmpty();
    }

    @Test
    @DisplayName("/other/greet 用 application.properties 里的前缀 Hi")
    void greetUsesConfiguredPrefix() {
        ResponseEntity<String> response = restTemplate.getForEntity("/other/greet?name=asura", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("Hi, asura");
    }

    @Test
    @DisplayName("/other/greet 不传 name 时是 world")
    void greetDefaultsToWorld() {
        ResponseEntity<String> response = restTemplate.getForEntity("/other/greet", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("Hi, world");
    }

    @Test
    @DisplayName("/other/properties 返回 JSON，字段名是契约而不是 record 的 toString")
    void propertiesAreBound() {
        ResponseEntity<String> response = restTemplate.getForEntity("/other/properties", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue();
        assertThat(response.getBody()).isEqualTo("{\"greeting\":\"Hi\"}");
    }
}