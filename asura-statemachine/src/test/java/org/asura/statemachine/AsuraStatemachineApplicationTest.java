package org.asura.statemachine;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class AsuraStatemachineApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraStatemachineApplication.class
                .isAnnotationPresent(SpringBootApplication.class)).isTrue();
    }

    @Test
    @DisplayName("main 是 public static void(String[])，打包后能直接启动")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraStatemachineApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }
}