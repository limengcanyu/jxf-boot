package org.asura.rabbitmq;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 启动类：{@code @ConfigurationPropertiesScan} 漏了不会编译失败，只会在取配置时炸。
 */
class AsuraRabbitmqApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口，并扫描 @ConfigurationProperties")
    void declaresApplicationAndPropertiesScan() {
        assertThat(AsuraRabbitmqApplication.class.isAnnotationPresent(SpringBootApplication.class)).isTrue();
        assertThat(AsuraRabbitmqApplication.class.isAnnotationPresent(ConfigurationPropertiesScan.class))
                .as("AsuraRabbitProperties 靠它注册").isTrue();
    }

    @Test
    @DisplayName("main 方法是 public static void(String[])")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraRabbitmqApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }
}