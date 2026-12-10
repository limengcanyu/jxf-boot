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

    public SslConfigure(@Value("${asura.ssl.http-port:0}") int httpPort) {
        this.httpPort = httpPort;
    }

    @Bean
    public ServletWebServerFactory servletContainer() {
        TomcatServletWebServerFactory tomcat = new TomcatServletWebServerFactory();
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
        return connector;
    }
}
