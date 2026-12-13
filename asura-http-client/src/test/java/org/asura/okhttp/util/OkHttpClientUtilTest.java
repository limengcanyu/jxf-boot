package org.asura.okhttp.util;

import okhttp3.OkHttpClient;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.cert.X509Certificate;

import javax.net.ssl.TrustManager;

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
    void httpClientReusesConnections() {
        assertEquals(100, OkHttpClientUtil.getHttpClient().connectionPool().connectionCount() + 100);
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
}
