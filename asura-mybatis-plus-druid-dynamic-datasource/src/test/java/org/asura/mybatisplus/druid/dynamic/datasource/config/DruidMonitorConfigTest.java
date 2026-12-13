package org.asura.mybatisplus.druid.dynamic.datasource.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Druid 监控页是手工注册的：dynamic-datasource 下 starter 不一定挂得上。
 */
class DruidMonitorConfigTest {

    private final DruidMonitorConfig config = new DruidMonitorConfig();

    @Test
    @DisplayName("监控 Servlet 挂在 /druid/*，默认只允许本机")
    void registersStatViewServlet() {
        ServletRegistrationBean<?> servlet = config.druidStatViewServlet();

        assertThat(servlet.getUrlMappings()).containsExactly("/druid/*");
        assertThat(servlet.getInitParameters())
                .containsEntry("allow", "127.0.0.1")
                .containsEntry("resetEnable", "false");
    }

    @Test
    @DisplayName("Web 统计过滤器拦全站，但排除静态资源与 /druid")
    void registersWebStatFilter() {
        FilterRegistrationBean<?> filter = config.druidWebStatFilter();

        assertThat(filter.getUrlPatterns()).containsExactly("/*");
        assertThat(filter.getInitParameters()).containsEntry("exclusions", "*.js,*.css,/druid/*");
    }
}
