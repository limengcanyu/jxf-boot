package org.asura.ssl.configure;

import org.apache.catalina.connector.Connector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.TomcatConnectorCustomizer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 额外 HTTP connector 的纯单元测试。
 *
 * <p>不需要起 Tomcat：只要看工厂上挂了几个 connector、端口是多少。
 * 原来这个端口写死 8080，与 {@code asura-admin} 冲突且关不掉，所以"0 表示关掉"这条必须钉住。
 *
 * <p>第二条要钉的是 {@code redirectPort}：Tomcat 的默认值是 443，而这里的 HTTPS 跑在 8146。
 * 不把两个 connector 的 {@code redirectPort} 对齐到真正的 HTTPS 端口，一旦应用里出现
 * "必须走安全通道"的约束，明文请求会被重定向到 {@code https://host:443}——那里没有监听。
 */
class SslConfigureTest {

    @SuppressWarnings("unchecked")
    private static Collection<TomcatConnectorCustomizer> connectorCustomizers(TomcatServletWebServerFactory factory) {
        return (Collection<TomcatConnectorCustomizer>) ReflectionTestUtils.getField(factory, "connectorCustomizers");
    }

    @Test
    @DisplayName("http-port 为 0 时不挂额外 connector")
    void noExtraConnectorWhenPortIsZero() {
        TomcatServletWebServerFactory factory =
                (TomcatServletWebServerFactory) new SslConfigure(0, 8146).servletContainer();

        Collection<Connector> connectors = factory.getAdditionalConnectors();
        assertTrue(connectors == null || connectors.isEmpty(), "默认不应挂任何明文 connector");
    }

    @Test
    @DisplayName("配置了 http-port 时挂一个使用该端口的明文 connector")
    void addsHttpConnectorWhenPortConfigured() {
        TomcatServletWebServerFactory factory =
                (TomcatServletWebServerFactory) new SslConfigure(8081, 8146).servletContainer();

        Collection<Connector> connectors = factory.getAdditionalConnectors();
        assertEquals(1, connectors.size());
        Connector connector = connectors.iterator().next();
        assertEquals(8081, connector.getPort());
        assertEquals("http", connector.getScheme());
        assertFalse(connector.getSecure());
        assertEquals(8146, connector.getRedirectPort(), "明文口的安全重定向要指向真正的 HTTPS 端口，不是 443");
    }

    @Test
    @DisplayName("主 connector 的 redirectPort 也被对齐到 HTTPS 端口")
    void mainConnectorRedirectPortIsAligned() {
        TomcatServletWebServerFactory factory =
                (TomcatServletWebServerFactory) new SslConfigure(0, 8146).servletContainer();

        Collection<TomcatConnectorCustomizer> customizers = connectorCustomizers(factory);
        assertEquals(1, customizers.size(), "主 connector 靠一个 customizer 设 redirectPort");

        Connector main = new Connector("org.apache.coyote.http11.Http11NioProtocol");
        assertEquals(443, main.getRedirectPort(), "Tomcat 的默认值，也是不打补丁时的现状");
        customizers.iterator().next().customize(main);
        assertEquals(8146, main.getRedirectPort());
    }

    @Test
    @DisplayName("server.port 为 0（随机端口）时不碰 redirectPort，避免设成非法值")
    void skipsRedirectPortWhenHttpsPortUnknown() {
        TomcatServletWebServerFactory factory =
                (TomcatServletWebServerFactory) new SslConfigure(8081, 0).servletContainer();

        assertTrue(connectorCustomizers(factory).isEmpty(), "端口未知时不该加 customizer");

        Connector connector = factory.getAdditionalConnectors().iterator().next();
        assertEquals(443, connector.getRedirectPort(), "端口未知时保留 Tomcat 默认值");
    }
}