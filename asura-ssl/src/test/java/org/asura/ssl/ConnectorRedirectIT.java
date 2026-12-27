package org.asura.ssl;

import org.apache.catalina.connector.Connector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 同时监听 http 与 https 时的 connector 对齐。
 *
 * <p>钉的是 {@code redirectPort}：Tomcat 的默认值是 443，而这里的 HTTPS 跑在 {@code server.port}。
 * 一旦应用里出现"必须走安全通道"的约束（Spring Security 的 {@code requiresSecure()}、
 * web.xml 的 {@code CONFIDENTIAL}），Tomcat 会把明文请求重定向到 {@code https://host:443}，
 * 那里没有任何东西在监听——浏览器只显示"拒绝连接"，看不出是端口没对齐。
 *
 * <p>两个端口都用 {@code ServerSocket(0)} 现取空闲端口，不写死，避免和本机其它服务撞车。
 * 因为端口是运行时才知道的，所以用 {@link DynamicPropertySource} 在上下文创建前注入，
 * 而不是把 {@code server.port} 留成 0——那样 {@code SslConfigure} 拿不到 HTTPS 端口。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
class ConnectorRedirectIT {

    /**
     * 端口在 {@link #ports} 里现取，不放在类初始化。
     *
     * <p>`freePort()` 是先关掉探测 socket 再交给 Tomcat bind 的，两步之间那段空窗就是
     * TOCTOU（`AdminClientRegistrationIT` 在 CI 上踩过：`PortInUseException`）。字段初始化到
     * 上下文启动之间还夹着类加载、Spring 装配，几百毫秒都算在空窗里；挪进
     * {@code @DynamicPropertySource}（紧挨着上下文创建）能把空窗压到最小。
     * 这里没法像 netty 那样整段重试——端口是上下文启动参数，重试要重建整个上下文。
     */
    private static int HTTPS_PORT;
    private static int HTTP_PORT;

    /** 明文请求用，字段复用（不在方法里 newHttpClient，见 TESTING.md 第 10 节）。 */
    private static final HttpClient PLAIN_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Autowired
    private WebServerApplicationContext context;

    @Autowired
    private RestTemplate restTemplate;

    @DynamicPropertySource
    static void ports(DynamicPropertyRegistry registry) {
        HTTPS_PORT = freePort();
        HTTP_PORT = freePort();
        registry.add("server.port", () -> HTTPS_PORT);
        registry.add("asura.ssl.http-port", () -> HTTP_PORT);
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Connector connector(String scheme) {
        TomcatWebServer server = (TomcatWebServer) context.getWebServer();
        for (Connector connector : server.getTomcat().getService().findConnectors()) {
            if (scheme.equals(connector.getScheme())) {
                return connector;
            }
        }
        throw new AssertionError("没有找到 scheme=" + scheme + " 的 connector");
    }

    @Test
    @DisplayName("两个 connector 的 redirectPort 都指向真正的 HTTPS 端口，而不是 443")
    void redirectPortPointsAtRealHttpsPort() {
        TomcatWebServer server = (TomcatWebServer) context.getWebServer();
        assertThat(server.getPort()).isEqualTo(HTTPS_PORT);

        Connector https = connector("https");
        assertThat(https.getLocalPort()).isEqualTo(HTTPS_PORT);
        assertThat(https.getRedirectPort()).isEqualTo(HTTPS_PORT);

        Connector http = connector("http");
        assertThat(http.getLocalPort()).isEqualTo(HTTP_PORT);
        assertThat(http.getRedirectPort())
                .as("明文口的安全重定向必须落在 8146 这一侧，而不是 Tomcat 默认的 443")
                .isEqualTo(HTTPS_PORT);
    }

    @Test
    @DisplayName("两个端口都能走到同一个 /echo：https 用信任库，http 直接明文")
    void bothPortsServeTheSameEndpoint() throws Exception {
        assertThat(restTemplate.getForObject("https://localhost:" + HTTPS_PORT + "/echo", String.class))
                .isEqualTo("hello ssl");

        HttpResponse<String> plain = PLAIN_CLIENT.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + HTTP_PORT + "/echo")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(plain.statusCode()).isEqualTo(200);
        assertThat(plain.body()).isEqualTo("hello ssl");
    }
}
