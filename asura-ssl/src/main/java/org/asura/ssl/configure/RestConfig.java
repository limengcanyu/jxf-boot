package org.asura.ssl.configure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import javax.net.ssl.SSLContext;

/**
 * 出站用的 {@link RestTemplate}。
 *
 * <p>注入的是 {@link SslConfig} 提供的、只信任自签证书的 {@link SSLContext}，
 * 而不是"信任一切"的工厂。生产环境换成官方 CA 签发的证书时，把这个 {@code SSLContext}
 * 换成 JDK 默认的即可，客户端代码不用动。
 */
@Configuration
public class RestConfig {

    @Bean
    public RestTemplate restTemplate(SSLContext sslContext) {
        return new RestTemplate(new HttpsClientRequestFactory(sslContext));
    }
}
