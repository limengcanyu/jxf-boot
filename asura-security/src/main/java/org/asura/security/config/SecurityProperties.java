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

    /** 令牌有效期下限：再短就没有意义，且多半是把分钟写成了裸数字。 */
    private static final Duration MIN_TTL = Duration.ofSeconds(1);

    /** 时钟偏移上限：再大就等于让过期令牌继续可用。 */
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    public record Jwt(
            @NotBlank String issuer,
            @NotBlank
            @Size(min = 64, message = "HS512 的密钥至少 64 个字符，请用 JWT_SECRET 注入一个随机串")
            String secret,
            @NotNull Duration ttl,
            Duration clockSkew) {

        /**
         * 令牌有效期与时钟偏移的启动期校验。
         *
         * <p>{@code ttl} 是 {@code Duration}，Spring Boot 对不带单位的数字按<b>毫秒</b>解析：
         * 配置里写 {@code ttl: 15}（本意 15 分钟）会得到 15 毫秒，登录照样成功、返回的令牌
         * 30 秒后全部 401（被 clockSkew 兜到 30 秒），启动无任何警告。真实端口复现：
         * {@code --app.security.jwt.ttl=15} 起的实例，登录成功后 35 秒请求一律
         * 「凭据已过期」，而配置文件里那行看起来完全正常。
         *
         * <p>偏移超过 5 分钟没有正当理由：它等于把过期令牌的可用时间整体往后推，
         * 而多实例时钟漂移通常是秒级。
         */
        public Jwt {
            if (ttl != null && ttl.compareTo(MIN_TTL) < 0) {
                throw new IllegalArgumentException(
                        "app.security.jwt.ttl 必须至少 1s（不带单位会按毫秒解析，15 表示 15 毫秒）：" + ttl);
            }
            if (clockSkew != null && clockSkew.isNegative()) {
                throw new IllegalArgumentException("app.security.jwt.clock-skew 不能为负：" + clockSkew);
            }
            if (clockSkew != null && clockSkew.compareTo(MAX_CLOCK_SKEW) > 0) {
                throw new IllegalArgumentException(
                        "app.security.jwt.clock-skew 不应超过 5 分钟，它会同时延长已过期令牌的可用时间：" + clockSkew);
            }
        }

        /** 允许的时钟偏移，默认 30 秒。 */
        public Duration clockSkewOrDefault() {
            return clockSkew == null ? Duration.ofSeconds(30) : clockSkew;
        }
    }

    public record Cors(List<String> allowedOrigins) {

        /**
         * 拒绝 {@code "*"}：装配里固定 {@code allowCredentials(true)}，而带凭证的跨域响应
         * 不允许 {@code Access-Control-Allow-Origin: *}。这个组合不会在启动时报错，
         * 而是在<b>每个带 Origin 的请求</b>上抛
         * {@code IllegalArgumentException}，客户端只看到 500。真实端口复现：
         * {@code --app.security.cors.allowed-origins='*'} 的实例能正常启动，
         * 预检请求直接断开、带 Origin 的登录请求 500。要在启动期就挡住。
         */
        public Cors {
            if (allowedOrigins != null && allowedOrigins.stream()
                    .anyMatch(origin -> origin != null && "*".equals(origin.trim()))) {
                throw new IllegalArgumentException(
                        "app.security.cors.allowed-origins 不能是 \"*\"：本服务带凭证跨域，必须列出具体来源");
            }
        }

        public List<String> allowedOriginsOrDefault() {
            return allowedOrigins == null || allowedOrigins.isEmpty()
                    ? List.of("http://localhost:5173")
                    : allowedOrigins;
        }
    }
}