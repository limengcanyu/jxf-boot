package org.asura.ai;

import org.asura.ai.config.DataSourceConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类与 Mapper 扫描。
 *
 * <p>{@code @MapperScan} 的包名写错不会编译失败，只会在注入 Mapper 时抛
 * {@code NoSuchBeanDefinitionException}；这里顺手把"包名指向真实 mapper 包"钉住。</p>
 */
class AsuraAiAgentApplicationTest {

    @Test
    @DisplayName("main 只是把参数交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraAiAgentApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
    }

    @Test
    @DisplayName("启动类与配置类可实例化（隐式构造器没有变成 private，覆盖率也少两行）")
    void classesAreInstantiable() {
        assertThat(new AsuraAiAgentApplication()).isNotNull();
        assertThat(new DataSourceConfig()).isNotNull();
    }

    @Test
    @DisplayName("@MapperScan 指向 org.asura.ai.mapper")
    void mapperScanPointsToRealPackage() {
        MapperScan scan = DataSourceConfig.class.getAnnotation(MapperScan.class);

        assertThat(scan).isNotNull();
        assertThat(scan.value()).containsExactly("org.asura.ai.mapper");
        assertThat(org.asura.ai.mapper.UserMapper.class.getPackageName()).isEqualTo(scan.value()[0]);
    }
}