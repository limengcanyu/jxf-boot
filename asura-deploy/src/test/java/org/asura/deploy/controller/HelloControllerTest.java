package org.asura.deploy.controller;

import org.asura.deploy.controller.HelloController.Greeting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /hello} 的那个"应用"。
 *
 * <p>它本身只有两件事：把 {@code env.current} 原样带出去、时间戳带时区。剩下的价值在
 * **属性缺失时的行为**——{@code ${env.current:unknown}} 的那个默认值如果被删掉，
 * 直接 `java -jar` 不传 profile 就会启动失败；而带上 profile 启动时它又必须真的读到文件里的值。
 * 两种都要测，且两种都绕开了 `@SpringBootTest`（起 Boot 上下文要 2 秒，这里只要 200 毫秒）。
 */
class HelloControllerTest {

    @Test
    @DisplayName("env 原样回显，时间戳带时区偏移")
    void echoesEnvAndZonedTime() {
        Greeting greeting = new HelloController("prd").hello();

        assertThat(greeting.env()).isEqualTo("prd");
        assertThat(greeting.at()).isNotNull();
        // OffsetDateTime 而不是 LocalDateTime：容器里默认 UTC 输出 Z，配了 TZ 输出 +08:00，都有 offset
        assertThat(greeting.at().getOffset()).isNotNull();
    }

    @Test
    @DisplayName("env.current 缺失时给 unknown，而不是启动失败")
    void fallsBackToUnknownWhenPropertyMissing() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("empty", Map.of()));
            context.registerBean(PropertySourcesPlaceholderConfigurer.class);
            context.register(HelloController.class);
            context.refresh();

            assertThat(context.getBean(HelloController.class).hello().env()).isEqualTo("unknown");
        }
    }

    @Test
    @DisplayName("env.current 存在时读到的是属性源里的值")
    void readsEnvFromPropertySource() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("env", Map.of("env.current", "dev")));
            context.registerBean(PropertySourcesPlaceholderConfigurer.class);
            context.register(HelloController.class);
            context.refresh();

            assertThat(context.getBean(HelloController.class).hello().env()).isEqualTo("dev");
        }
    }

}