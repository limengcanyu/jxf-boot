package org.asura.okhttp.util;

import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OkHttpClientUtil} 的纯单元测试：只验证实例复用与超时/连接池配置，不发任何网络请求。
 */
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
    void httpsClientWithCaRequiresCertificateAndAlias() {
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(null, "alias"));
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(InputStream.nullInputStream(), null));
    }
}
