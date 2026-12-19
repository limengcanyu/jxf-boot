package org.asura.auto.configuration;

import org.asura.auto.configuration.other.OtherAutoConfiguration;
import org.asura.auto.configuration.other.OtherGreeter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 注册方式本身的回归测试：这模块曾经把自动配置写进 {@code spring.factories}，
 * Boot 3 起那个键不再被读取，于是"自定义自动配置"这个卖点从来没生效过。
 *
 * <p>所以这里不只测条件注解，还要测<b>注册文件</b>，以及真起一个只开自动配置的上下文。</p>
 */
class AutoConfigurationRegistrationTest {

    private static final String IMPORTS_PATH =
            "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    @Configuration
    @EnableAutoConfiguration
    static class AutoConfigurationOnly {
    }

    private static String readClasspath(String path) throws IOException {
        try (InputStream in = AutoConfigurationRegistrationTest.class.getClassLoader().getResourceAsStream(path)) {
            assertThat(in).as("classpath 上找不到 %s", path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("AutoConfiguration.imports 里登记了本模块的自动配置类")
    void importsFileDeclaresAutoConfiguration() throws IOException {
        assertThat(readClasspath(IMPORTS_PATH).strip())
                .isEqualTo(OtherAutoConfiguration.class.getName());
    }

    @Test
    @DisplayName("classpath 上所有 spring.factories 都不再指向本模块的自动配置，避免退回旧写法")
    void springFactoriesNoLongerDeclaresAutoConfiguration() throws IOException {
        Enumeration<URL> urls = getClass().getClassLoader().getResources("META-INF/spring.factories");
        while (urls.hasMoreElements()) {
            URL url = urls.nextElement();
            try (InputStream in = url.openStream()) {
                String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertThat(content)
                        .as("%s 里仍登记了 %s", url, OtherAutoConfiguration.class.getName())
                        .doesNotContain(OtherAutoConfiguration.class.getName());
            }
        }
    }

    @Test
    @DisplayName("只开自动配置（不做组件扫描）也能装配出 OtherGreeter")
    void autoConfigurationIsPickedUpBySpringBoot() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AutoConfigurationOnly.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off", "spring.main.log-startup-info=false")
                .run()) {
            assertThat(context.getBeanNamesForType(OtherGreeter.class)).hasSize(1);
        }
    }

    @Test
    @DisplayName("开关关闭时，只开自动配置的上下文里没有 OtherGreeter")
    void autoConfigurationRespectsSwitch() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AutoConfigurationOnly.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off", "spring.main.log-startup-info=false",
                        "asura.other.enabled=false")
                .run()) {
            assertThat(context.getBeanNamesForType(OtherGreeter.class)).isEmpty();
        }
    }

}