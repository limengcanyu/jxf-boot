package org.asura.custom.starter.test.web;

import java.net.URI;
import java.time.Duration;

import org.asura.custom.starter.autoconfigure.AcmeProperties;
import org.asura.custom.starter.service.AcmeService;
import org.asura.custom.starter.test.exception.AcmeDisabledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 控制器不依赖容器也能验：/{@code ObjectProvider} 给空就说明"开关关掉"，
 * 此时必须抛 {@link AcmeDisabledException}（→503），而不是 NPE（→500）。
 *
 * <p>签名正确性不在这里断言——那是 {@code AcmeApiIT} 的事，用独立算出的期望值比对；
 * 这里只钉"有没有能力"和"参数校验的顺序"（先校验 payload，再取服务）。
 */
class AcmeControllerTest {

    private static final AcmeProperties PROPERTIES = new AcmeProperties(
            true, URI.create("https://acme.example.com"), "demo-secret", true, Duration.ofSeconds(2));

    @Test
    @DisplayName("服务在时 info 反映的是生效配置")
    void infoReportsEffectiveProperties() {
        AcmeController controller = new AcmeController(provider(new AcmeService(PROPERTIES)), PROPERTIES);

        var info = controller.info();

        assertThat(info.enabled()).isTrue();
        assertThat(info.baseUrl()).isEqualTo("https://acme.example.com");
        assertThat(info.loginTimeout()).isEqualTo("2000ms");
        assertThat(info.apiKeyConfigured()).isTrue();
    }

    @Test
    @DisplayName("开关关掉：info 说明未启用，sign/location 抛 503 语义的异常")
    void disabledServiceIsServiceUnavailable() {
        AcmeController controller = new AcmeController(provider(null), PROPERTIES);

        assertThat(controller.info().enabled()).isFalse();
        assertThatThrownBy(() -> controller.sign(new org.asura.custom.starter.test.web.dto.SignRequest("hello")))
                .isInstanceOf(AcmeDisabledException.class);
        assertThatThrownBy(() -> controller.location("example.com"))
                .isInstanceOf(AcmeDisabledException.class);
    }

    @Test
    @DisplayName("签名成功：返回算法名、64 位十六进制摘要、明文长度")
    void signReturnsAlgorithmDigestAndLength() {
        AcmeController controller = new AcmeController(provider(new AcmeService(PROPERTIES)), PROPERTIES);

        var response = controller.sign(new org.asura.custom.starter.test.web.dto.SignRequest("hello"));

        assertThat(response.algorithm()).isEqualTo("HmacSHA256");
        assertThat(response.signature()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(response.payloadLength()).isEqualTo(5);
    }

    @Test
    @DisplayName("来源校验：同源放行、子域放行、外站拒绝")
    void locationUsesConfiguredHost() {
        AcmeController controller = new AcmeController(provider(new AcmeService(PROPERTIES)), PROPERTIES);

        assertThat(controller.location("acme.example.com").allowed()).isTrue();
        assertThat(controller.location("cdn.acme.example.com").allowed()).isTrue();
        assertThat(controller.location("evil.example.org").allowed()).isFalse();
        assertThat(controller.location(null).allowed()).isFalse();
    }

    @Test
    @DisplayName("payload 校验发生在取服务之前：关闭状态下空 payload 仍是 400 而不是 503")
    void payloadValidationRunsBeforeServiceLookup() {
        AcmeController controller = new AcmeController(provider(null), PROPERTIES);

        assertThatThrownBy(() -> controller.sign(new org.asura.custom.starter.test.web.dto.SignRequest(" ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("payload 不能为空");
    }

    private static ObjectProvider<AcmeService> provider(AcmeService service) {
        return new ObjectProvider<>() {
            @Override
            public AcmeService getObject(Object... args) {
                if (service == null) {
                    throw new IllegalStateException("no bean");
                }
                return service;
            }

            @Override
            public AcmeService getIfAvailable() {
                return service;
            }

            @Override
            public AcmeService getIfUnique() {
                return service;
            }

            @Override
            public AcmeService getObject() {
                return getObject(new Object[0]);
            }
        };
    }

}