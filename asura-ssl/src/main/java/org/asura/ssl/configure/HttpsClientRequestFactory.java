package org.asura.ssl.configure;

import org.springframework.http.client.SimpleClientHttpRequestFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.HttpURLConnection;

/**
 * 让 {@link org.springframework.web.client.RestTemplate} 用指定的 {@link SSLContext} 发请求。
 *
 * <p>原实现有三个问题，都改掉了：
 * <ul>
 *   <li>{@code TrustManager} 全放过——等于不校验对端身份；</li>
 *   <li>强制 {@code setEnabledProtocols(new String[]{"TLSv1"})}——TLSv1 早已被 JDK 的
 *       {@code jdk.tls.disabledAlgorithms} 禁用，强制使用会让握手直接失败；</li>
 *   <li>{@code catch (Exception e) { e.printStackTrace(); }}——把异常吞掉后继续走未配置的连接，
 *       真正的错误信息只剩控制台里一行堆栈。</li>
 * </ul>
 *
 * <p>{@code HttpsURLConnection} 的默认 {@code HostnameVerifier} 保持不变：
 * 证书 SAN 里有 {@code localhost}，正常校验就能通过，不需要额外放宽。
 */
public class HttpsClientRequestFactory extends SimpleClientHttpRequestFactory {

    private final SSLContext sslContext;

    public HttpsClientRequestFactory(SSLContext sslContext) {
        this.sslContext = sslContext;
    }

    @Override
    protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
        if (connection instanceof HttpsURLConnection httpsConnection) {
            httpsConnection.setSSLSocketFactory(sslContext.getSocketFactory());
        }
        super.prepareConnection(connection, httpMethod);
    }
}
