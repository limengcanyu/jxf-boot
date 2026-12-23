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

        /** 远端地址，必须是带 host 的绝对地址；用于 origin 同源校验。 */
        @DefaultValue("https://acme.example.com") URI baseUrl,

        /** 签名密钥。为空时 {@code sign} 会明确报错，而不是签出一个空密钥的哈希。 */
        String apiKey,

        /** 是否校验调用来源与 {@link #baseUrl} 同源。 */
        @DefaultValue("true") boolean checkLocation,

        /** 连接超时，必须是正数。 */
        @DefaultValue("3s") Duration loginTimeout) {

    public AcmeProperties {
        // 只判 host 会放进 "//evil.com"：它有 host、没有 scheme，是网络路径引用（network-path reference），
        // 不是绝对地址。isAbsolute() 必须一起判，否则这条配置能起、baseUrl() 返回 "//evil.com"
        if (baseUrl == null || baseUrl.getHost() == null || !baseUrl.isAbsolute()) {
            throw new IllegalArgumentException(
                    "acme.base-url 必须是带 host 的绝对地址（含 scheme，如 https://acme.example.com），实际为："
                            + (baseUrl == null ? "null" : baseUrl));
        }
        if (loginTimeout == null || loginTimeout.isZero() || loginTimeout.isNegative()) {
            throw new IllegalArgumentException("acme.login-timeout 必须大于 0，例如 3s");
        }
    }

    /** 未配置密钥时不暴露 null，让调用方用 {@link #hasApiKey()} 判断。 */
    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * 可用于展示/记日志的 base-url：<b>去掉 userInfo</b>。
     *
     * <p>{@code https://user:pass@host} 这种地址在真实部署里很常见（basic auth 写在 URL 里），
     * 而 {@code URI.toString()} 会把它原样吐出来——一旦进了 {@code describe()} 的日志或者
     * {@code /api/acme/info} 的响应，等于把凭据贴到看板上。展示用这个方法，真正发请求仍用 {@link #baseUrl()}。</p>
     *
     * @return 不含 userInfo 的地址；本来就没有 userInfo 时原样返回
     */
    public String displayBaseUrl() {
        if (baseUrl.getUserInfo() == null) {
            return baseUrl.toString();
        }
        // 各段用 raw 版本拼，避免再次编码；不重建 URI 对象是因为它抛受检异常，
        // 而这里"重建失败"是不可能发生的分支——留着只会多一段永远走不到的代码
        String port = baseUrl.getPort() == -1 ? "" : ":" + baseUrl.getPort();
        // 能过构造校验的一定是 hierarchical URI，rawPath 不会是 null（空路径是 ""）
        String path = baseUrl.getRawPath();
        String query = baseUrl.getRawQuery() == null ? "" : "?" + baseUrl.getRawQuery();
        return baseUrl.getScheme() + "://" + baseUrl.getHost() + port + path + query;
    }
}
