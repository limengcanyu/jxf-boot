package org.asura.ssl.configure;

import static org.assertj.core.api.Assertions.assertThat;

import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

/**
 * 出站 RestTemplate 必须用带信任库的工厂，而不是默认工厂。
 *
 * <p>这一条是"整改会不会被回滚"的守卫：默认 {@code RestTemplate} 同样能发 HTTPS 请求，
 * 用 JDK 默认信任库访问自签证书才会失败。所以只断言"bean 不是 null"没有意义，
 * 要断言工厂类型与它内部那个 SSLContext 就是注入进来的那个。</p>
 */
class RestConfigTest {

    @Test
    @DisplayName("RestTemplate 使用 HttpsClientRequestFactory，并持有传入的 SSLContext")
    void usesHttpsFactoryWithGivenContext() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, null, null);

        RestTemplate restTemplate = new RestConfig().restTemplate(context);

        Object factory = ReflectionTestUtils.getField(restTemplate, "requestFactory");
        assertThat(factory).isInstanceOf(HttpsClientRequestFactory.class);
        assertThat(ReflectionTestUtils.getField(factory, "sslContext")).isSameAs(context);
    }
}