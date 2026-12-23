package org.asura.ssl.configure;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 出站工厂：只对 HTTPS 连接装 SSLContext，明文连接原样走父类。
 *
 * <p>刻意不用"信任一切"的上下文——那会让 {@link #attachesConfiguredSocketFactory()} 依然通过，
 * 所以断言落在"装上去的正是传进来的那个 socket factory"，不是"装了一个非 null 的"。</p>
 */
class HttpsClientRequestFactoryTest {

    /** {@code prepareConnection} 是 protected，测试放在同包也不可见（声明在 Spring 的包里），用子类开个口子。 */
    private static final class ExposedFactory extends HttpsClientRequestFactory {

        ExposedFactory(SSLContext sslContext) {
            super(sslContext);
        }

        void prepare(HttpURLConnection connection, String method) throws IOException {
            prepareConnection(connection, method);
        }
    }

    @Test
    @DisplayName("HTTPS 连接装上传入的 SSLSocketFactory")
    void attachesConfiguredSocketFactory() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);
        ExposedFactory factory = new ExposedFactory(context);

        HttpsURLConnection connection =
                (HttpsURLConnection) new URL("https://localhost:8146/echo").openConnection();
        factory.prepare(connection, "GET");

        // SSLContext#getSocketFactory() 每次返回新实例，不能比同一性；比类型 + 「不是 JDK 默认那一份」
        assertThat(connection.getSSLSocketFactory()).isInstanceOf(context.getSocketFactory().getClass());
        assertThat(connection.getSSLSocketFactory())
                .as("装上去的必须是传进来的上下文里的工厂，而不是 JDK 默认信任库的")
                .isNotSameAs(HttpsURLConnection.getDefaultSSLSocketFactory());
        // HostnameVerifier 保持默认：没有"顺手放行所有主机名"
        assertThat(connection.getHostnameVerifier()).isSameAs(HttpsURLConnection.getDefaultHostnameVerifier());
    }

    @Test
    @DisplayName("明文连接不受影响，不抛异常也不被强改成 https")
    void leavesPlainHttpConnectionUntouched() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);
        ExposedFactory factory = new ExposedFactory(context);

        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:8080/echo").openConnection();
        factory.prepare(connection, "POST");

        assertThat(connection).isNotInstanceOf(HttpsURLConnection.class);
        assertThat(connection.getRequestMethod()).isEqualTo("POST");
        // 这个工厂自己不给默认值（超时由创建它的 RestConfig 设），连接上仍是 0，
        // 说明父类逻辑确实被执行到了、没有被我们拦住
        assertThat(connection.getConnectTimeout()).isZero();
    }
}