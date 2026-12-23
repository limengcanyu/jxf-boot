package org.asura.ssl.configure;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.ServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 让同一个进程同时监听 HTTPS 与 HTTP。
 *
 * <p>HTTPS 端口由 {@code server.port} 决定，{@code server.ssl.*} 仍由 Boot 的
 * {@code ServletWebServerFactoryCustomizer} 应用到这个 bean 上；这里只额外挂一个明文 connector。
 *
 * <p>原实现把 HTTP 端口写死成 8080，与 {@code asura-admin} 冲突，且没有办法关掉。
 * 现在由 {@code asura.ssl.http-port} 控制，{@code 0} 表示不开启（默认）。
 */
@Configuration
public class SslConfigure {

    private final int httpPort;
    private final int httpsPort;

    public SslConfigure(@Value("${asura.ssl.http-port:0}") int httpPort,
                        @Value("${server.port:0}") int httpsPort) {
        this.httpPort = httpPort;
        this.httpsPort = httpsPort;
    }

    @Bean
    public ServletWebServerFactory servletContainer() {
        TomcatServletWebServerFactory tomcat = new TomcatServletWebServerFactory();
        if (httpsPort > 0) {
            // Tomcat 的 redirectPort 默认是 443，而这里的 HTTPS 跑在 server.port（8146）。
            // 不设的话，一旦应用里出现"必须走安全通道"的约束（Spring Security 的 requiresSecure、
            // web.xml 的 CONFIDENTIAL），Tomcat 会把明文请求重定向到 https://host:443，
            // 那里没有任何东西在监听——浏览器只看到"拒绝连接"，看不出是端口没对齐。
            tomcat.addConnectorCustomizers(connector -> connector.setRedirectPort(httpsPort));
        }
        if (httpPort > 0) {
            tomcat.addAdditionalConnectors(httpConnector());
        }
        return tomcat;
    }

    private Connector httpConnector() {
        Connector connector = new Connector("org.apache.coyote.http11.Http11NioProtocol");
        connector.setPort(httpPort);
        connector.setSecure(false);
        connector.setScheme("http");
        if (httpsPort > 0) {
            // 附加 connector 不经过 factory 的 connectorCustomizers，得自己设一次
            connector.setRedirectPort(httpsPort);
        }
        return connector;
    }
}