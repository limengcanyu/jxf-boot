package org.asura.pulsar;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.pulsar.config.PulsarTopics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类上的 {@code @ConfigurationPropertiesScan} 不是可选项：
 * {@link PulsarTopics} 是 record，没有它就不会被注册成 bean，注入时才发现。
 */
@DisplayName("AsuraPulsarApplication")
class AsuraPulsarApplicationTest {

    @Test
    @DisplayName("扫描配置属性类，否则 PulsarTopics 注入不到")
    void scansConfigurationProperties() {
        assertThat(AsuraPulsarApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraPulsarApplication.class.getAnnotation(ConfigurationPropertiesScan.class))
                .as("PulsarTopics 是 record，没有这个注解就不会成为 bean")
                .isNotNull();
    }

    @Test
    @DisplayName("启动类可被实例化：Spring Boot 把主类当配置类创建实例")
    void instantiable() {
        assertThat(new AsuraPulsarApplication()).isNotNull();
    }

    @Test
    @DisplayName("启动类与配置属性类处于可扫描的层级下")
    void packageLayout() throws Exception {
        assertThat(AsuraPulsarApplication.class.getPackageName()).isEqualTo("org.asura.pulsar");
        assertThat(PulsarTopics.class.getPackageName()).startsWith("org.asura.pulsar");
        assertThat(AsuraPulsarApplication.class.getDeclaredConstructor()).isNotNull();
    }
}