package org.asura.auto.configuration.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.auto.configuration.other.OtherGreeter;
import org.asura.auto.configuration.other.OtherProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

/**
 * 控制器只做一件事：把"有没有这个 Bean"翻译成 HTTP。
 *
 * <p>关键在于它注入的是 {@link ObjectProvider} 而不是 {@link OtherGreeter}——
 * 后者在 {@code asura.other.enabled=false} 时不存在，构造注入会直接让整个应用起不来。
 * 所以"拿不到 Bean"这条路径是正常功能，不是异常分支，必须覆盖。
 */
class OtherControllerTest {

    private final OtherGreeter greeter = new OtherGreeter(new OtherProperties("Hi"));

    private OtherController controllerWith(OtherGreeter available) {
        @SuppressWarnings("unchecked")
        ObjectProvider<OtherGreeter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(available);
        return new OtherController(provider);
    }

    @Test
    @DisplayName("Bean 在：greet 返回 200 与拼好的问候语")
    void greetWhenBeanPresent() {
        ResponseEntity<String> response = controllerWith(greeter).greet("asura");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("Hi, asura");
    }

    @Test
    @DisplayName("Bean 在：properties 返回 200 与 JSON 字段，而不是 record 的 toString")
    void propertiesWhenBeanPresent() {
        ResponseEntity<Object> response = controllerWith(greeter).properties();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 曾经返回 String.valueOf(properties) = "OtherProperties[enabled=true, greeting=Hi]"：
        // 客户端拿到的是 Java 实现细节，record 一改字段响应体就变
        assertThat(response.getBody()).isEqualTo(Map.of("greeting", "Hi"));
    }

    @Test
    @DisplayName("Bean 不在：greet 返回 503 且说明开关，而不是抛 500")
    void greetWhenBeanMissing() {
        ResponseEntity<String> response = controllerWith(null).greet("asura");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo("asura.other.enabled=false，OtherGreeter 未装配");
    }

    @Test
    @DisplayName("Bean 不在：properties 同样返回 503")
    void propertiesWhenBeanMissing() {
        ResponseEntity<Object> response = controllerWith(null).properties();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isEqualTo("asura.other.enabled=false，OtherGreeter 未装配");
    }
}