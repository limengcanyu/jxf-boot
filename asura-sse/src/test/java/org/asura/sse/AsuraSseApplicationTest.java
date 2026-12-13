package org.asura.sse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 启动类。注解漏了不会编译失败，只会在启动那一刻炸。
 */
class AsuraSseApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraSseApplication.class.isAnnotationPresent(SpringBootApplication.class)).isTrue();
    }

    @Test
    @DisplayName("main 方法是 public static void(String[])，打包后能直接启动")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraSseApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }
}