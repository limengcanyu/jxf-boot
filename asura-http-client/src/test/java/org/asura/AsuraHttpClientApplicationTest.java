package org.asura;

import org.apache.catalina.connector.Connector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * 明文 HTTP 附加端口。
 *
 * <p>这段代码的价值只在"开关 + 端口号真的传进 connector"：开了以后 curl 不用带 {@code -k}，
 * 关掉就只剩 HTTPS 端口。测的是 connector 是否被挂上去、scheme 是否被标成 http。
 */
class AsuraHttpClientApplicationTest {

    private final AsuraHttpClientApplication application = new AsuraHttpClientApplication();

    private static AsuraHttpClientApplication.HttpConnectorProperties props(boolean enabled, int port) {
        AsuraHttpClientApplication.HttpConnectorProperties p =
                new AsuraHttpClientApplication.HttpConnectorProperties();
        p.setEnabled(enabled);
        p.setPort(port);
        return p;
    }

    @Test
    @DisplayName("开关打开时挂一个明文 connector，端口与 scheme 都按配置来")
    void enabledAddsPlainHttpConnector() {
        TomcatServletWebServerFactory factory = (TomcatServletWebServerFactory)
                application.servletContainer(props(true, 8082));

        List<Connector> connectors = factory.getAdditionalConnectors();
        assertThat(connectors).hasSize(1);
        Connector connector = connectors.getFirst();
        assertThat(connector.getPort()).isEqualTo(8082);
        assertThat(connector.getScheme()).isEqualTo("http");
        assertThat(connector.getSecure()).isFalse();
    }

    @Test
    @DisplayName("开关关闭时不挂任何附加 connector（只留主端口）")
    void disabledAddsNothing() {
        TomcatServletWebServerFactory factory = (TomcatServletWebServerFactory)
                application.servletContainer(props(false, 8082));

        assertThat(factory.getAdditionalConnectors()).isEmpty();
    }

    @Test
    @DisplayName("默认值：开启、8082（避开 asura-admin 的 8080）")
    void defaults() {
        AsuraHttpClientApplication.HttpConnectorProperties p =
                new AsuraHttpClientApplication.HttpConnectorProperties();

        assertThat(p.isEnabled()).isTrue();
        assertThat(p.getPort()).isEqualTo(8082);
    }

    @Test
    @DisplayName("main 把启动交给这个类自己：传错类时扫描不到任何 bean，症状是 404 而不是启动失败")
    void mainDelegatesToSpringApplicationWithThisClass() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(any(Class.class), any(String[].class))).thenReturn(null);

            AsuraHttpClientApplication.main(new String[]{"--server.port=0"});

            spring.verify(() -> SpringApplication.run(AsuraHttpClientApplication.class,
                    new String[]{"--server.port=0"}));
        }
    }
}
