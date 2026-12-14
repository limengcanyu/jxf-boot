package org.asura.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import java.lang.reflect.Modifier;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.asura.security.config.MybatisPlusConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类与 Mapper 扫描：注解写错不会编译失败，只有启动时才炸。
 *
 * <p>{@code @MapperScan} 的包名必须指向本模块真实的 {@code persist} 包——
 * 写成模板里的 {@code com.spring.boot} 时，注入 {@code UserAccountMapper} 会抛
 * {@code NoSuchBeanDefinitionException}，整个应用起不来。</p>
 */
class AsuraSecurityApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraSecurityApplication.class.isAnnotationPresent(SpringBootApplication.class)).isTrue();
    }

    @Test
    @DisplayName("main 方法存在且是 public static void(String[])，打包后能直接启动")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraSecurityApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }

    @Test
    @DisplayName("@MapperScan 指向本模块真实的 persist 包")
    void mapperScanPointsToRealPackage() {
        MapperScan scan = MybatisPlusConfig.class.getAnnotation(MapperScan.class);

        assertThat(scan).isNotNull();
        assertThat(scan.value()).containsExactly("org.asura.security.persist");
        assertThat(org.asura.security.persist.UserAccountMapper.class.getPackageName())
                .isEqualTo(scan.value()[0]);
    }

    @Test
    @DisplayName("main 只是把参数交给 SpringApplication.run，自己不掺业务逻辑")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> staticRun = mockStatic(SpringApplication.class)) {
            AsuraSecurityApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
    }

    @Test
    @DisplayName("配置类可以被实例化（隐式构造器没有变成 private）")
    void configClassesAreInstantiable() {
        // 隐式构造器记在类声明那一行，不 new 一次覆盖率永远差 1 行
        assertThat(new AsuraSecurityApplication()).isNotNull();
        assertThat(new MybatisPlusConfig()).isNotNull();
        assertThat(new org.asura.security.config.SecurityConfig()).isNotNull();
    }
}
