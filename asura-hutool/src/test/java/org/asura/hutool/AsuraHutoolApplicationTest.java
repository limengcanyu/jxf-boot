package org.asura.hutool;

import org.asura.hutool.config.HutoolProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类：注解、配置绑定、入口委托。
 *
 * <p>这里不起 Spring 上下文（{@code HutoolDemoService} 的构造校验交给它的单测），
 * 只钉两件"改了就静默出问题"的事：`@EnableConfigurationProperties` 在不在、
 * `main` 有没有把 args 交给 `SpringApplication.run`。
 */
class AsuraHutoolApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraHutoolApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("显式启用 HutoolProperties 绑定，去掉之后所有配置项都是默认值/空")
    void enablesPropertiesBinding() {
        EnableConfigurationProperties annotation =
                AsuraHutoolApplication.class.getAnnotation(EnableConfigurationProperties.class);

        assertThat(annotation).as("没有它时 HutoolProperties 不会被注册，aes-key 恒为 null，启动即失败").isNotNull();
        assertThat(annotation.value()).containsExactly(HutoolProperties.class);
    }

    @Test
    @DisplayName("main 把参数原样交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraHutoolApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraHutoolApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("启动类能直接实例化")
    void canBeInstantiated() {
        assertThat(new AsuraHutoolApplication()).isNotNull();
    }

}