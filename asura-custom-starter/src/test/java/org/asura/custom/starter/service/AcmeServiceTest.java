package org.asura.custom.starter.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;

import javax.crypto.Mac;

import org.asura.custom.starter.autoconfigure.AcmeProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AcmeServiceTest {

    private static final URI BASE_URL = URI.create("https://acme.example.com");

    private static AcmeService service(String apiKey, boolean checkLocation) {
        return new AcmeService(new AcmeProperties(BASE_URL, apiKey, checkLocation, Duration.ofSeconds(3)));
    }

    @Test
    @DisplayName("同样的密钥和内容签出同样的十六进制摘要")
    void signIsDeterministic() {
        AcmeService service = service("secret", true);

        // 期望值由 Python 的 hmac.new(b"secret", b"hello", sha256) 独立算出，不是从被测实现里抄的
        assertThat(service.sign("hello"))
                .isEqualTo("88aab3ede8d3adf94d26ab90d3bafd4a2083070c3bcce9c014ee04a443847c0b");
        assertThat(service.sign("hello")).isEqualTo(service.sign("hello"));
        assertThat(service.sign("hello")).isNotEqualTo(service.sign("hello "));
    }

    @Test
    @DisplayName("未配置 api-key 时不签出一个空密钥的哈希，而是明确报错")
    void signFailsWithoutApiKey() {
        assertThatIllegalStateException()
                .isThrownBy(() -> service(null, true).sign("hello"))
                .withMessageContaining("acme.api-key");
    }

    @Test
    @DisplayName("payload 为 null 时抛 IllegalArgumentException")
    void signRejectsNullPayload() {
        assertThatIllegalArgumentException().isThrownBy(() -> service("secret", true).sign(null));
    }

    @Test
    @DisplayName("算法在当前 JVM 上不可用：包成 IllegalStateException 并带上原因，不吞成 null 摘要")
    void signWrapsSecurityException() {
        AcmeService broken = new AcmeService(new AcmeProperties(BASE_URL, "secret", true, Duration.ofSeconds(3))) {
            @Override
            protected Mac newMac() throws GeneralSecurityException {
                throw new NoSuchAlgorithmException("HmacSHA256 不可用");
            }
        };

        assertThatIllegalStateException()
                .isThrownBy(() -> broken.sign("hello"))
                .withMessageContaining("HMAC 初始化失败")
                .withMessageContaining("HmacSHA256 不可用")
                .withCauseInstanceOf(NoSuchAlgorithmException.class);
    }

    @Test
    @DisplayName("check-location 打开时只放行同源与子域")
    void locationChecksOriginWhenEnabled() {
        AcmeService service = service("secret", true);

        assertThat(service.locationAllowed("acme.example.com")).isTrue();
        assertThat(service.locationAllowed("ACME.Example.COM")).isTrue();
        assertThat(service.locationAllowed("api.acme.example.com")).isTrue();
        assertThat(service.locationAllowed("evil.com")).isFalse();
        assertThat(service.locationAllowed("acme.example.com.evil.com")).isFalse();
        assertThat(service.locationAllowed(null)).isFalse();
        assertThat(service.locationAllowed(" ")).isFalse();
    }

    @Test
    @DisplayName("check-location 关闭时一律放行")
    void locationAlwaysAllowedWhenDisabled() {
        AcmeService service = service("secret", false);

        assertThat(service.locationAllowed("evil.com")).isTrue();
        assertThat(service.locationAllowed(null)).isTrue();
    }

    @Test
    @DisplayName("describe 是只读摘要：不回显密钥本身，只说明是否配了")
    void describeDoesNotLeakApiKey() {
        String description = service("secret", true).describe();

        assertThat(description)
                .contains("baseUrl=https://acme.example.com")
                .contains("checkLocation=true")
                .contains("loginTimeout=PT3S")
                .contains("apiKeyConfigured=true")
                .doesNotContain("secret");
    }

    @Test
    @DisplayName("配置里的 base-url 与 login-timeout 原样暴露给调用方")
    void exposesConfiguredValues() {
        AcmeService service = service("secret", true);

        assertThat(service.baseUrl()).isEqualTo("https://acme.example.com");
        assertThat(service.displayBaseUrl()).isEqualTo("https://acme.example.com");
        assertThat(service.loginTimeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(service.checkLocation()).isTrue();
    }

    @Test
    @DisplayName("acme.check-location=false 要原样透出，别写死 true")
    void checkLocationCanBeTurnedOff() {
        assertThat(service("secret", false).checkLocation()).isFalse();
    }
}
