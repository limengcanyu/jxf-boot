package org.asura.basic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类契约：整仓只能有一个入口，三组演示靠同一个 {@code @SpringBootApplication} 扫描 {@code org.asura}。
 *
 * <p>整改前有三个启动类，想用 profile 切换演示 —— profile 换不了启动类，
 * 起 aop 入口时 audit 与 validation 的组件根本不会被扫描。</p>
 */
class AsuraBasicApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口，且扫描范围覆盖三组演示所在的 org.asura")
    void isSpringBootApplication() {
        SpringBootApplication annotation = AsuraBasicApplication.class.getAnnotation(SpringBootApplication.class);

        assertThat(annotation).isNotNull();
        // 不限制 basePackages 时按启动类所在包（org.asura.basic）扫描，三组演示都是它的子包
        assertThat(AsuraBasicApplication.class.getPackageName()).isEqualTo("org.asura.basic");
        assertThat(AsuraBasicApplication.class.getPackageName()).startsWith("org.asura");
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraBasicApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 把主类与 args 原样交给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraBasicApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraBasicApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("main 是 public static void(String[])，打包成 jar 后能直接启动")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraBasicApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }
}