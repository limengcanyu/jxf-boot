package org.asura.okhttp.util;

import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.cert.X509Certificate;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OkHttpClientUtil} 的纯单元测试：只验证实例复用与超时/连接池配置，不发任何网络请求。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OkHttpClientUtilTest {

    @Test
    void httpClientIsSingleton() {
        OkHttpClient first = OkHttpClientUtil.getHttpClient();
        OkHttpClient second = OkHttpClientUtil.getHttpClient();
        assertSame(first, second, "工具类方法注释承诺同一个实例，不能每次新建");
    }

    @Test
    void httpClientHasConfiguredTimeouts() {
        OkHttpClient client = OkHttpClientUtil.getHttpClient();
        assertEquals(60_000, client.connectTimeoutMillis());
        assertEquals(100_000, client.readTimeoutMillis());
        assertEquals(60_000, client.writeTimeoutMillis());
    }

    @Test
    void httpClientUsesConfiguredConnectionPool() throws Exception {
        // 原来这里是 assertEquals(100, connectionCount() + 100)——恒等式，删掉实现也照样绿。
        // 连接池的最大空闲数与保活时间是 private 字段，OkHttp 没有公开 getter，只能反射读；
        // 读不到就说明 OkHttp 内部结构变了，让测试红在"结构变了"而不是悄悄放过。
        ConnectionPool pool = OkHttpClientUtil.getHttpClient().connectionPool();
        Field delegateField = ConnectionPool.class.getDeclaredField("delegate");
        delegateField.setAccessible(true);
        Object realPool = delegateField.get(pool);

        Field maxIdle = realPool.getClass().getDeclaredField("maxIdleConnections");
        maxIdle.setAccessible(true);
        Field keepAlive = realPool.getClass().getDeclaredField("keepAliveDurationNs");
        keepAlive.setAccessible(true);

        assertEquals(100, maxIdle.getInt(realPool), "最大空闲连接数");
        assertEquals(TimeUnit.MINUTES.toNanos(5), keepAlive.getLong(realPool), "空闲连接保活 5 分钟");
    }

    @Test
    void connectionPoolIsNotSharedBetweenHttpAndHttpsClients() throws Exception {
        // 两个客户端各自 build 一次、各自 new 一个池：写错成共享时，
        // 一边的 evictAll 会把另一边的长连接一起踢掉
        assertNotSame(OkHttpClientUtil.getHttpClient().connectionPool(),
                OkHttpClientUtil.getHttpsClient().connectionPool());
    }

    @Test
    void httpsClientSkipsCertificateValidation() throws Exception {
        OkHttpClient client = OkHttpClientUtil.getHttpsClient();
        assertSame(client, OkHttpClientUtil.getHttpsClient(), "HTTPS 客户端也应当是单例");
        assertNotNull(client.sslSocketFactory(), "应当换上自定义 SSL 工厂");
        assertNotNull(client.hostnameVerifier(), "不校验 CA 时应设置 hostnameVerifier 跳过域名匹配");
        // 与明文 HTTP 客户端的默认 SSL 工厂不是同一个，说明确实替换过
        assertNotSame(OkHttpClientUtil.getHttpClient().sslSocketFactory(), client.sslSocketFactory());
    }

    @Test
    @Order(1)
    void httpsClientWithCaRequiresCertificateAndAlias() {
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(null, "alias"));
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(InputStream.nullInputStream(), null));
    }

    @Test
    @Order(2)
    void httpsClientWithRealCaBuildsVerifyClient() throws Exception {
        // 必须是第二个跑：一旦建好 verifyCa 客户端就被静态缓存，但参数校验在其之前
        try (InputStream ca = new ClassPathResource("client/ds.crt").getInputStream()) {
            OkHttpClient client = OkHttpClientUtil.getHttpsClient(ca, "asura-test");

            assertNotNull(client.sslSocketFactory(), "校验证书的客户端要换上装了 CA 的 SSL 工厂");
            assertSame(client, OkHttpClientUtil.getHttpsClient(null, null), "建好后复用同一个实例");
            // 校验 CA 的客户端不应跳过 hostname 校验
            assertNotSame(Boolean.TRUE, client.hostnameVerifier() == null);
        }
    }

    @Test
    @Order(3)
    @SuppressWarnings("unchecked")
    void trustAllTrustManagerAcceptsAnything() throws Exception {
        OkHttpClientUtil.getHttpsClient();

        Field field = OkHttpClientUtil.class.getDeclaredField("trustManager");
        field.setAccessible(true);
        TrustManager manager = (TrustManager) field.get(null);
        javax.net.ssl.X509TrustManager x509 = (javax.net.ssl.X509TrustManager) manager;

        // 这两个方法体是空的，作用就是"什么都不校验"——调用不抛即符合预期
        x509.checkClientTrusted(null, "RSA");
        x509.checkServerTrusted(null, "RSA");
        X509Certificate[] issuers = x509.getAcceptedIssuers();
        assertNotNull(issuers);
        assertEquals(0, issuers.length, "不信任任何 CA，返回空数组而不是 null");
    }

    @Test
    @DisplayName("TrustManager 结果不是「唯一一个 X509」时立刻报错，别等到 SSLContext.init 才炸")
    void requireSingleX509TrustManagerRejectsUnexpected() throws Exception {
        X509TrustManager x509 = OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{newTrustAllManager()});
        assertNotNull(x509);

        org.junit.jupiter.api.function.Executable none = () -> OkHttpClientUtil.requireSingleX509TrustManager(new TrustManager[0]);
        org.junit.jupiter.api.function.Executable two = () -> OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{x509, x509});
        org.junit.jupiter.api.function.Executable wrongType = () -> OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{new TrustManager() {}});
        org.junit.jupiter.api.function.Executable nil = () -> OkHttpClientUtil.requireSingleX509TrustManager(null);

        assertThrows(IllegalStateException.class, none);
        assertThrows(IllegalStateException.class, two);
        assertThrows(IllegalStateException.class, wrongType);
        assertThrows(IllegalStateException.class, nil);

        try {
            two.execute();
        } catch (Throwable e) {
            assertTrue(e.getMessage().contains("Unexpected default trust managers"), "报错要带上实际拿到的数组：" + e.getMessage());
        }
    }

    private static X509TrustManager newTrustAllManager() {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }
}
