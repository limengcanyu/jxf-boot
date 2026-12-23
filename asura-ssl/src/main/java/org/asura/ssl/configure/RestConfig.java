package org.asura.ssl.configure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import javax.net.ssl.SSLContext;
import java.time.Duration;

/**
 * 出站用的 {@link RestTemplate}。
 *
 * <p>注入的是 {@link SslConfig} 提供的、只信任自签证书的 {@link SSLContext}，
 * 而不是"信任一切"的工厂。生产环境换成官方 CA 签发的证书时，把这个 {@code SSLContext}
 * 换成 JDK 默认的即可，客户端代码不用动。
 *
 * <p>连接与读取都要有超时。{@code SimpleClientHttpRequestFactory} 的默认值是 {@code 0}，
 * 在 {@code HttpURLConnection} 里就是"无限等"：对端接受了 TCP 连接却不回响应（负载高、被墙、
 * 忘配 keep-alive）时，调用线程会一直挂在那里，线程池占满之后整个应用一起不可用。
 * 这两个值按"出站调用"的经验值给，按需覆盖。
 */
@Configuration
public class RestConfig {

    @Bean
    public RestTemplate restTemplate(SSLContext sslContext,
                                     @Value("${asura.ssl.connect-timeout:3s}") Duration connectTimeout,
                                     @Value("${asura.ssl.read-timeout:10s}") Duration readTimeout) {
        HttpsClientRequestFactory factory = new HttpsClientRequestFactory(sslContext);
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }
}