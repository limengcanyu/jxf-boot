package org.asura;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.ServletWebServerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 模块唯一启动类。
 *
 * <p>原来这个模块里有两个 {@code @SpringBootApplication}（okhttp 一个、restTemplate 一个），
 * 都抢 9527 端口，起一个另一个就绑定失败，而且 {@code @SpringBootTest} 只能靠"测试类所在包向上找"
 * 才勉强各找各的配置类，非常脆弱。现在合并成一个，扫描 {@code org.asura}，
 * okhttp 与 restTemplate 两组示例共存于同一个应用。
 */
@SpringBootApplication
@EnableConfigurationProperties(AsuraHttpClientApplication.HttpConnectorProperties.class)
public class AsuraHttpClientApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraHttpClientApplication.class, args);
    }

    /**
     * 同时开一个明文 HTTP 端口，便于用 curl 直接验证而不用带 {@code -k}。
     *
     * @param properties 端口配置，见 {@code asura.http.*}
     */
    @Bean
    public ServletWebServerFactory servletContainer(HttpConnectorProperties properties) {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory();
        if (properties.isEnabled()) {
            Connector connector = new Connector("org.apache.coyote.http11.Http11NioProtocol");
            connector.setScheme("http");
            connector.setSecure(false);
            connector.setPort(properties.getPort());
            factory.addAdditionalConnectors(connector);
        }
        return factory;
    }

    /**
     * 明文 HTTP 附加端口的配置。
     */
    @ConfigurationProperties(prefix = "asura.http")
    public static class HttpConnectorProperties {

        /** 是否额外监听一个明文 HTTP 端口。 */
        private boolean enabled = true;

        /** 明文 HTTP 端口，避开 8080（asura-admin 在用）。 */
        private int port = 8082;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }
}
