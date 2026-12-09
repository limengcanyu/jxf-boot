package org.asura.custom.starter.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.asura.custom.starter.service.AcmeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 自动配置契约测试。
 *
 * <p>用 {@link ApplicationContextRunner} 而不是 @SpringBootTest：它只建一个最小的
 * AnnotationConfigApplicationContext，不启动应用、不绑端口、不扫描业务包，
 * 断言的是"哪些条件成立时装配了什么"，这正是 starter 唯一该保证的东西。
 */
class AcmeAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AcmeAutoConfiguration.class));

    @Test
    @DisplayName("什么都不配也能装配，默认值来自 @DefaultValue")
    void backsOffWithDefaults() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(AcmeService.class);
            AcmeProperties properties = context.getBean(AcmeProperties.class);
            assertThat(properties.enabled()).isTrue();
            assertThat(properties.baseUrl()).hasToString("https://acme.example.com");
            assertThat(properties.checkLocation()).isTrue();
            assertThat(properties.loginTimeout()).isEqualTo(Duration.ofSeconds(3));
            assertThat(properties.hasApiKey()).isFalse();
        });
    }

    @Test
    @DisplayName("acme.enabled=false 时只关能力，AcmeProperties 仍然可注入")
    void backsOffWhenDisabled() {
        runner.withPropertyValues("acme.enabled=false", "acme.api-key=secret").run(context -> {
            assertThat(context).doesNotHaveBean(AcmeService.class);
            assertThat(context).hasSingleBean(AcmeProperties.class);
            assertThat(context.getBean(AcmeProperties.class).enabled()).isFalse();
            assertThat(context).hasNotFailed();
        });
    }

    @Test
    @DisplayName("使用方自己声明 AcmeService 时 starter 让位")
    void backsOffWhenUserProvidesBean() {
        runner.withUserConfiguration(CustomServiceConfiguration.class)
                .withPropertyValues("acme.api-key=secret")
                .run(context -> {
                    assertThat(context).hasSingleBean(AcmeService.class);
                    assertThat(context.getBean(AcmeService.class).describe()).contains("custom=true");
                });
    }

    @Test
    @DisplayName("配置非法时启动失败，错误里点名是哪个属性")
    void failsFastOnInvalidConfiguration() {
        runner.withPropertyValues("acme.base-url=/relative").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseMessage("acme.base-url 必须是带 host 的绝对地址，例如 https://acme.example.com");
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomServiceConfiguration {

        @Bean
        AcmeService customAcmeService(AcmeProperties properties) {
            return new AcmeService(properties) {
                @Override
                public String describe() {
                    return super.describe() + " custom=true";
                }
            };
        }
    }
}
