package org.asura.ssl.configure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.security.KeyStore;

/**
 * 客户端的 SSL 上下文：只信任 {@code asura.ssl.trust-store} 里的证书。
 *
 * <p>原实现是 {@code TrustManager} 直接放过所有证书（{@code checkServerTrusted} 空实现），
 * 等于把 HTTPS 降级成"加密但不认证"——中间人拿任何自签证书都能通。
 * 这里改成用真正的信任库校验，代价只是多一个 {@code truststore.p12} 文件。
 *
 * <p>信任库和密钥库分开：客户端只需要对方的证书（公钥），不需要也不应该拿到私钥。
 */
@Configuration
public class SslConfig {

    /**
     * @param trustStoreType 信任库格式；只支持 {@code PKCS12} 时，用户换成 JKS 的信任库会在启动期报
     *                       "not found"，看起来像文件损坏。这是配置项而不是常量。
     */
    @Bean
    public SSLContext sslContext(@Value("${asura.ssl.trust-store}") Resource trustStore,
                                 @Value("${asura.ssl.trust-store-password}") String password,
                                 @Value("${asura.ssl.trust-store-type:PKCS12}") String trustStoreType)
            throws Exception {
        KeyStore keyStore = KeyStore.getInstance(trustStoreType);
        try (InputStream in = trustStore.getInputStream()) {
            keyStore.load(in, password.toCharArray());
        }

        TrustManagerFactory trustManagerFactory =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagerFactory.init(keyStore);

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trustManagerFactory.getTrustManagers(), null);
        return sslContext;
    }
}
