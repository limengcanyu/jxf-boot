package org.asura.security.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * 安全相关配置。
 * <p>
 * 密钥来自环境变量，且强制最小长度：{@code Keys.hmacShaKeyFor} 对 HS512 要求 512 位（64 字节），
 * 短密钥会抛 {@code WeakKeyException}——那是启动期的模糊报错，不如在这里就给出一句人话。
 */
@Validated
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(@Valid @NotNull Jwt jwt, @Valid @NotNull Cors cors) {

    public record Jwt(
            @NotBlank String issuer,
            @NotBlank
            @Size(min = 64, message = "HS512 的密钥至少 64 个字符，请用 JWT_SECRET 注入一个随机串")
            String secret,
            @NotNull Duration ttl,
            Duration clockSkew) {

        /** 允许的时钟偏移，默认 30 秒。 */
        public Duration clockSkewOrDefault() {
            return clockSkew == null ? Duration.ofSeconds(30) : clockSkew;
        }
    }

    public record Cors(List<String> allowedOrigins) {

        public List<String> allowedOriginsOrDefault() {
            return allowedOrigins == null || allowedOrigins.isEmpty()
                    ? List.of("http://localhost:5173")
                    : allowedOrigins;
        }
    }
}