package org.asura.sse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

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

    @Test
    @DisplayName("main 真的把参数交给 SpringApplication.run，不是自己 new 上下文")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraSseApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraSseApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("启动类能直接实例化")
    void canBeInstantiated() {
        assertThat(new AsuraSseApplication()).isNotNull();
    }
}