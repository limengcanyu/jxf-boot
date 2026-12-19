package org.asura.ssl.configure;

import org.apache.catalina.connector.Connector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 额外 HTTP connector 的纯单元测试。
 *
 * <p>不需要起 Tomcat：只要看工厂上挂了几个 connector、端口是多少。
 * 原来这个端口写死 8080，与 {@code asura-admin} 冲突且关不掉，所以"0 表示关掉"这条必须钉住。
 */
class SslConfigureTest {

    @Test
    @DisplayName("http-port 为 0 时不挂额外 connector")
    void noExtraConnectorWhenPortIsZero() {
        TomcatServletWebServerFactory factory = (TomcatServletWebServerFactory) new SslConfigure(0).servletContainer();

        Collection<Connector> connectors = factory.getAdditionalConnectors();
        assertTrue(connectors == null || connectors.isEmpty(), "默认不应挂任何明文 connector");
    }

    @Test
    @DisplayName("配置了 http-port 时挂一个使用该端口的明文 connector")
    void addsHttpConnectorWhenPortConfigured() {
        TomcatServletWebServerFactory factory = (TomcatServletWebServerFactory) new SslConfigure(8081).servletContainer();

        Collection<Connector> connectors = factory.getAdditionalConnectors();
        assertEquals(1, connectors.size());
        Connector connector = connectors.iterator().next();
        assertEquals(8081, connector.getPort());
        assertEquals("http", connector.getScheme());
    }
}
