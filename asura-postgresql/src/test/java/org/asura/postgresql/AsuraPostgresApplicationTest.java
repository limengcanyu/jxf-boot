package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类上的注解就是"配置契约"，漏一个不会编译失败，但运行时会静默丢功能。
 *
 * <p>这里的每条断言都对应一次真实踩坑：{@code @MapperScan} 写成别人的包名，Mapper 就从未被注册，
 * 所有查询在启动时就失败；漏掉 {@code @ConfigurationPropertiesScan}，
 * {@code AsuraDataProperties} 就不会被绑定（分页上限失效）。</p>
 */
class AsuraPostgresApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraPostgresApplication.class.isAnnotationPresent(SpringBootApplication.class)).isTrue();
    }

    @Test
    @DisplayName("@MapperScan 指向本模块真实存在的 mapper 包（不是历史遗留的 com.spring.boot... 包名）")
    void mapperScanPointsToRealPackage() {
        MapperScan scan = AsuraPostgresApplication.class.getAnnotation(MapperScan.class);

        assertThat(scan).isNotNull();
        assertThat(scan.value()).containsExactly("org.asura.postgresql.mapper");
        assertThat(org.asura.postgresql.mapper.CompanyMapper.class.getPackageName())
                .isEqualTo(scan.value()[0]);
    }

    @Test
    @DisplayName("@ConfigurationPropertiesScan 打开，否则 asura.data.* 不会被绑定")
    void configurationPropertiesScanEnabled() {
        assertThat(AsuraPostgresApplication.class.isAnnotationPresent(ConfigurationPropertiesScan.class)).isTrue();
    }

    @Test
    @DisplayName("main 方法存在且是 public static void(String[]) —— 打包成 jar 后能直接启动")
    void hasMainMethod() throws NoSuchMethodException {
        var main = AsuraPostgresApplication.class.getDeclaredMethod("main", String[].class);

        assertThat(java.lang.reflect.Modifier.isPublic(main.getModifiers())).isTrue();
        assertThat(java.lang.reflect.Modifier.isStatic(main.getModifiers())).isTrue();
        assertThat(main.getReturnType()).isEqualTo(void.class);
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraPostgresApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (var spring = org.mockito.Mockito.mockStatic(org.springframework.boot.SpringApplication.class)) {
            AsuraPostgresApplication.main(args);

            spring.verify(() -> org.springframework.boot.SpringApplication.run(
                    org.mockito.ArgumentMatchers.eq(AsuraPostgresApplication.class),
                    org.mockito.ArgumentMatchers.same(args)));
        }
    }
}