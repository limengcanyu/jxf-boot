package org.asura.custom.starter.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AcmePropertiesTest {

    private static AcmeProperties properties(URI baseUrl, String apiKey, Duration loginTimeout) {
        return new AcmeProperties(true, baseUrl, apiKey, true, loginTimeout);
    }

    @Test
    @DisplayName("base-url 缺少 host 时构造失败，并说明该配哪个属性")
    void rejectsBaseUrlWithoutHost() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(URI.create("/relative"), "k", Duration.ofSeconds(3)))
                .withMessageContaining("acme.base-url");
    }

    @Test
    @DisplayName("login-timeout 为 0 或负数时构造失败")
    void rejectsNonPositiveLoginTimeout() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(URI.create("https://acme.example.com"), "k", Duration.ZERO))
                .withMessageContaining("acme.login-timeout");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(URI.create("https://acme.example.com"), "k", Duration.ofSeconds(-1)))
                .withMessageContaining("acme.login-timeout");
    }

    @Test
    @DisplayName("api-key 未配置或为空白时 hasApiKey 为 false")
    void detectsMissingApiKey() {
        URI baseUrl = URI.create("https://acme.example.com");
        assertThat(properties(baseUrl, null, Duration.ofSeconds(3)).hasApiKey()).isFalse();
        assertThat(properties(baseUrl, "   ", Duration.ofSeconds(3)).hasApiKey()).isFalse();
        assertThat(properties(baseUrl, "secret", Duration.ofSeconds(3)).hasApiKey()).isTrue();
    }
}
