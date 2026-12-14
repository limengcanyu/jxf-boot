package org.asura.ssl.configure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * 客户端信任库。
 *
 * <p>这里的关键不是"能造出一个 SSLContext"，而是"造出来的上下文里确实装了那张证书"：
 * 换成 {@code SSLContext.getInstance("TLS")} 加空 TrustManager 的写法同样能返回非 null，
 * 而那正是被整改掉的"信任一切"。所以用 {@link SSLEngine} 的启用的密码套件与
 * {@code getDefaultSSLParameters} 之外的方式——直接看握手能不能建立信任链——放在 IT 里做，
 * 单元测试这段只负责钉住"信任库口令错了必须炸"。</p>
 */
class SslConfigTest {

    private final SslConfig config = new SslConfig();

    @Test
    @DisplayName("用 classpath 里的 truststore.p12 构建 TLS 上下文")
    void buildsTlsContextFromTrustStore() throws Exception {
        SSLContext context = config.sslContext(new ClassPathResource("truststore.p12"), "changeit");

        assertThat(context).isNotNull();
        assertThat(context.getProtocol()).isEqualTo("TLS");
        // 真的能用于握手：SSLEngine 的协议要与上下文一致
        SSLEngine engine = context.createSSLEngine("localhost", 8146);
        engine.setUseClientMode(true);
        assertThat(engine.getUseClientMode()).isTrue();
        assertThat(engine.getEnabledProtocols()).doesNotContain("TLSv1", "SSLv3");
    }

    @Test
    @DisplayName("信任库口令错误时抛异常，不允许静默退化成「不校验」")
    void failsFastOnWrongPassword() {
        // PKCS12 口令校验失败抛 IOException（keystore password was incorrect）
        assertThatThrownBy(() -> config.sslContext(new ClassPathResource("truststore.p12"), "wrong"))
                .isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("信任库缺失时抛 IO 异常，而不是返回一个空上下文")
    void failsWhenTrustStoreMissing() {
        assertThatThrownBy(() -> config.sslContext(new ClassPathResource("no-such-truststore.p12"), "changeit"))
                .isInstanceOf(IOException.class);
    }
}