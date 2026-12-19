package org.asura.custom.starter.autoconfigure;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Acme 客户端的配置。
 *
 * <p>用 record 而不是可变 POJO：配置在启动时绑定一次就不该再改，
 * 不可变对象天然线程安全，也避免"运行中被某个 Bean 改了配置"这类难查的问题。
 *
 * <p>校验放在紧凑构造器里，不依赖 Bean Validation：starter 因此不用引
 * {@code spring-boot-starter-validation}（它会把 Hibernate Validator 强加给使用者）。
 * 绑定失败时 Spring Boot 会把异常包成 {@code BindException} 并指出是哪个属性。
 */
@ConfigurationProperties("acme")
public record AcmeProperties(

        /** 关掉后 {@code AcmeService} 不装配，使用方要靠 ObjectProvider 取，不能强依赖。 */
        @DefaultValue("true") boolean enabled,

        /** 远端地址，必须是带 host 的绝对地址；用于 origin 同源校验。 */
        @DefaultValue("https://acme.example.com") URI baseUrl,

        /** 签名密钥。为空时 {@code sign} 会明确报错，而不是签出一个空密钥的哈希。 */
        String apiKey,

        /** 是否校验调用来源与 {@link #baseUrl} 同源。 */
        @DefaultValue("true") boolean checkLocation,

        /** 连接超时，必须是正数。 */
        @DefaultValue("3s") Duration loginTimeout) {

    public AcmeProperties {
        if (baseUrl == null || baseUrl.getHost() == null) {
            throw new IllegalArgumentException("acme.base-url 必须是带 host 的绝对地址，例如 https://acme.example.com");
        }
        if (loginTimeout == null || loginTimeout.isZero() || loginTimeout.isNegative()) {
            throw new IllegalArgumentException("acme.login-timeout 必须大于 0，例如 3s");
        }
    }

    /** 未配置密钥时不暴露 null，让调用方用 {@link #hasApiKey()} 判断。 */
    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
