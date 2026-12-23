package org.asura.custom.starter.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AcmePropertiesTest {

    private static AcmeProperties properties(URI baseUrl, String apiKey, Duration loginTimeout) {
        return new AcmeProperties(baseUrl, apiKey, true, loginTimeout);
    }

    @Test
    @DisplayName("base-url 缺少 host 时构造失败，并说明该配哪个属性")
    void rejectsBaseUrlWithoutHost() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(URI.create("/relative"), "k", Duration.ofSeconds(3)))
                .withMessageContaining("acme.base-url");
    }

    @Test
    @DisplayName("base-url 没有 scheme 时也拒绝：//evil.com 有 host，但不是绝对地址")
    void rejectsNetworkPathReference() {
        // 原来只判 getHost()，//evil.com 能过；错误消息却说"必须是绝对地址"，说一套做一套
        URI networkPath = URI.create("//evil.com");
        assertThat(networkPath.getHost()).isEqualTo("evil.com");
        assertThat(networkPath.isAbsolute()).isFalse();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(networkPath, "k", Duration.ofSeconds(3)))
                .withMessageContaining("绝对地址")
                .withMessageContaining("//evil.com");
    }

    @Test
    @DisplayName("base-url 为 null 时给出同样的提示，而不是 NPE")
    void rejectsNullBaseUrl() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(null, "k", Duration.ofSeconds(3)))
                .withMessageContaining("acme.base-url")
                .withMessageContaining("null");
    }

    @Test
    @DisplayName("login-timeout 为 null 时构造失败")
    void rejectsNullLoginTimeout() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(URI.create("https://acme.example.com"), "k", null))
                .withMessageContaining("acme.login-timeout");
    }

    @Test
    @DisplayName("展示用的 base-url 不含 userInfo，完整地址仍然保留")
    void displayBaseUrlHidesUserInfo() {
        AcmeProperties withCredentials = properties(
                URI.create("https://user:pass@acme.example.com:8443/api"), "k", Duration.ofSeconds(3));

        assertThat(withCredentials.baseUrl().toString())
                .isEqualTo("https://user:pass@acme.example.com:8443/api");
        assertThat(withCredentials.displayBaseUrl())
                .isEqualTo("https://acme.example.com:8443/api")
                .doesNotContain("user")
                .doesNotContain("pass");
    }

    @Test
    @DisplayName("展示地址：没端口、没路径、没查询串时不多拼出分隔符")
    void displayBaseUrlWithoutOptionalParts() {
        AcmeProperties bare = properties(
                URI.create("https://user:pass@acme.example.com"), "k", Duration.ofSeconds(3));

        assertThat(bare.displayBaseUrl()).isEqualTo("https://acme.example.com");
    }

    @Test
    @DisplayName("展示地址保留查询串，但绝不带凭据")
    void displayBaseUrlKeepsQuery() {
        AcmeProperties withQuery = properties(
                URI.create("https://user:pass@acme.example.com/api?v=1"), "k", Duration.ofSeconds(3));

        assertThat(withQuery.displayBaseUrl()).isEqualTo("https://acme.example.com/api?v=1");
    }

    @Test
    @DisplayName("没有 userInfo 时展示地址与完整地址一致")
    void displayBaseUrlIsUnchangedWithoutUserInfo() {
        AcmeProperties plain = properties(URI.create("https://acme.example.com"), "k", Duration.ofSeconds(3));

        assertThat(plain.displayBaseUrl()).isEqualTo(plain.baseUrl().toString());
    }

    @Test
    @DisplayName("属性类里不再有 enabled 字段，开关只由条件注解读")
    void propertiesDoNotDuplicateTheSwitch() {
        assertThat(AcmeProperties.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContain("enabled");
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
