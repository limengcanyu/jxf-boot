package org.asura.ssl.configure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * 出站 RestTemplate 必须用带信任库的工厂，而不是默认工厂。
 *
 * <p>这一条是"整改会不会被回滚"的守卫：默认 {@code RestTemplate} 同样能发 HTTPS 请求，
 * 用 JDK 默认信任库访问自签证书才会失败。所以只断言"bean 不是 null"没有意义，
 * 要断言工厂类型与它内部那个 SSLContext 就是注入进来的那个。
 *
 * <p>第二条钉超时。{@code SimpleClientHttpRequestFactory} 的默认值在 {@code HttpURLConnection}
 * 语义里是"永远等"：对端接了 TCP 连接却不回包（负载高、被墙、忘配 keep-alive）时，
 * 调用线程会一直挂着，线程池占满之后整个应用一起不可用。Spring 7 的工厂没有超时 getter，
 * 所以这条只能从行为上验——真起一个只 accept、不回包的 server，请求必须在配置的时间内失败。
 */
class RestConfigTest {

    @Test
    @DisplayName("RestTemplate 使用 HttpsClientRequestFactory，并持有传入的 SSLContext")
    void usesHttpsFactoryWithGivenContext() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);

        RestTemplate restTemplate =
                new RestConfig().restTemplate(context, Duration.ofSeconds(3), Duration.ofSeconds(3));

        Object factory = ReflectionTestUtils.getField(restTemplate, "requestFactory");
        assertThat(factory).isInstanceOf(HttpsClientRequestFactory.class);
        assertThat(ReflectionTestUtils.getField(factory, "sslContext")).isSameAs(context);
    }

    @Test
    @DisplayName("连接超时与读取超时都真的写进工厂：只验行为的话，删掉 setConnectTimeout 照样绿")
    void bothTimeoutsAreWrittenIntoFactory() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);

        RestTemplate restTemplate = new RestConfig()
                .restTemplate(context, Duration.ofMillis(1234), Duration.ofMillis(5678));

        Object factory = ReflectionTestUtils.getField(restTemplate, "requestFactory");
        assertThat(ReflectionTestUtils.getField(factory, "connectTimeout"))
                .as("连接超时是独立的失败模式：连不上和连上不回包不是一回事")
                .isEqualTo(1234);
        assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(5678);
    }

    @Test
    @Timeout(20)
    @DisplayName("读超时真的生效：对端接了连接不回包，请求按配置的时间失败而不是永久挂住")
    void readTimeoutActuallyFires() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread acceptor = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    // 接住就不说话：模拟"端口通、服务卡住"
                    Thread.sleep(8000);
                } catch (Exception ignored) {
                    // 测试结束时 socket 被关掉，这里会抛，忽略
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, null, null);
            RestTemplate restTemplate =
                    new RestConfig().restTemplate(context, Duration.ofSeconds(1), Duration.ofSeconds(1));

            long start = System.nanoTime();
            assertThatThrownBy(() -> restTemplate.getForObject(
                    "http://localhost:" + server.getLocalPort() + "/x", String.class))
                    .isInstanceOf(ResourceAccessException.class)
                    .hasRootCauseInstanceOf(SocketTimeoutException.class);

            // 1 秒超时，留足调度余量；没有超时的话这里会等满 8 秒
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(5));
        }
    }
}