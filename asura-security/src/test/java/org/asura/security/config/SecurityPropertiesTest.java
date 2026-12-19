package org.asura.security.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置的<b>兜底默认值</b>与启动期校验。
 *
 * <p>默认值不是随手写的：时钟偏移兜住多实例间的小幅偏差；CORS 默认只放行本地前端，
 * 没人配的时候宁可连不上，也不要用 {@code "*"} 把门打开。校验则要保证短密钥在启动期就报错，
 * 而不是等到第一次签发令牌时抛 {@code WeakKeyException}。</p>
 */
class SecurityPropertiesTest {

    private static final String VALID_SECRET = "0".repeat(64);

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static SecurityProperties properties(String secret, Duration clockSkew, List<String> origins) {
        return new SecurityProperties(
                new SecurityProperties.Jwt("asura", secret, Duration.ofMinutes(15), clockSkew),
                new SecurityProperties.Cors(origins));
    }

    @Test
    @DisplayName("clockSkew 未配置 → 30 秒")
    void defaultClockSkew() {
        assertThat(properties(VALID_SECRET, null, null).jwt().clockSkewOrDefault())
                .isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("clockSkew 显式配置（含 0）→ 原样使用，不被默认值覆盖")
    void explicitClockSkewWins() {
        assertThat(properties(VALID_SECRET, Duration.ZERO, null).jwt().clockSkewOrDefault())
                .isEqualTo(Duration.ZERO);
        assertThat(properties(VALID_SECRET, Duration.ofSeconds(5), null).jwt().clockSkewOrDefault())
                .isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("allowedOrigins 为 null 或空列表 → 回落到本地前端地址")
    void defaultCorsOrigins() {
        assertThat(properties(VALID_SECRET, null, null).cors().allowedOriginsOrDefault())
                .containsExactly("http://localhost:5173");
        assertThat(properties(VALID_SECRET, null, List.of()).cors().allowedOriginsOrDefault())
                .containsExactly("http://localhost:5173");
    }

    @Test
    @DisplayName("配置了来源 → 原样使用")
    void explicitCorsOriginsWin() {
        assertThat(properties(VALID_SECRET, null, List.of("https://app.example.com")).cors().allowedOriginsOrDefault())
                .containsExactly("https://app.example.com");
    }

    @Test
    @DisplayName("密钥短于 64 字符 → 校验失败，消息直接给出修法")
    void shortSecretIsRejected() {
        var violations = validator.validate(properties("too-short", null, null));

        assertThat(violations)
                .singleElement()
                .satisfies(violation -> {
                    assertThat(violation.getPropertyPath().toString()).isEqualTo("jwt.secret");
                    assertThat(violation.getMessage()).contains("JWT_SECRET");
                });
    }

    @Test
    @DisplayName("合法密钥 → 零违规（防止校验规则被改得过严）")
    void validSecretPasses() {
        assertThat(validator.validate(properties(VALID_SECRET, null, null))).isEmpty();
    }

    @Test
    @DisplayName("issuer 空白 / ttl 为空 → 各自报错")
    void blankIssuerAndMissingTtlAreRejected() {
        SecurityProperties blank = new SecurityProperties(
                new SecurityProperties.Jwt(" ", VALID_SECRET, null, null),
                new SecurityProperties.Cors(null));

        assertThat(validator.validate(blank))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("jwt.issuer", "jwt.ttl");
    }
}