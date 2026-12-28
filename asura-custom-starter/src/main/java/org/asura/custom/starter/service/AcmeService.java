package org.asura.custom.starter.service;


import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.asura.custom.starter.autoconfigure.AcmeProperties;

/**
 * Acme 客户端能力：给请求签名、判断来源是否同源。
 *
 * <p>不可变、无状态：所有可变输入都在构造时由 {@link AcmeProperties} 固定，
 * 因此可以被多个线程共享，也不需要 {@code @Scope("prototype")}。
 *
 * <p>原实现只有一个 {@code print()} 返回 {@code this.toString()}——Lombok 生成的
 * {@code toString} 依赖字段顺序，加一个字段返回内容就变了，既不能当 API 也不能当断言依据。
 */
public class AcmeService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final AcmeProperties properties;

    public AcmeService(AcmeProperties properties) {
        this.properties = properties;
    }

    /**
     * 完整地址，含 userInfo——真正要发请求的地方才用。
     *
     * @return {@code acme.base-url} 的原样字符串
     */
    public String baseUrl() {
        return properties.baseUrl().toString();
    }

    /**
     * 可展示的地址，去掉 userInfo。
     *
     * @return 不含凭据的地址
     */
    public String displayBaseUrl() {
        return properties.displayBaseUrl();
    }

    public Duration loginTimeout() {
        return properties.loginTimeout();
    }

    public boolean checkLocation() {
        return properties.checkLocation();
    }

    /**
     * 用 {@code acme.api-key} 对 payload 做 HMAC-SHA256，返回小写十六进制。
     *
     * <p>同样的输入必须得到同样的输出——签名是幂等且确定的，测试才敢直接断言字符串。
     */
    public String sign(String payload) {
        if (payload == null) {
            throw new IllegalArgumentException("payload 不能为 null");
        }
        if (!properties.hasApiKey()) {
            throw new IllegalStateException("acme.api-key 未配置，无法签名");
        }
        try {
            Mac mac = newMac();
            mac.init(new SecretKeySpec(properties.apiKey().getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC 初始化失败：" + exception.getMessage(), exception);
        }
    }

    /**
     * 建一个 HMAC 实例。
     *
     * <p>抽成受保护方法只有一个原因：{@code HmacSHA256} 是 JCA 必备算法，正常 JVM 上永远成功，
     * 下面那个 {@code catch (GeneralSecurityException)} 否则一行都执行不到——覆盖率会永远差这两行。
     * 测试用子类覆盖它抛出 {@code NoSuchAlgorithmException}，把"算法不可用时怎么报错"钉住。
     */
    protected Mac newMac() throws GeneralSecurityException {
        return Mac.getInstance(HMAC_ALGORITHM);
    }

    /**
     * 来源是否被允许。{@code checkLocation=false} 时一律放行；
     * 打开时要求 host 与 {@code acme.base-url} 的 host 相同（大小写不敏感，允许子域）。
     */
    public boolean locationAllowed(String originHost) {
        if (!properties.checkLocation()) {
            return true;
        }
        if (originHost == null || originHost.isBlank()) {
            return false;
        }
        String origin = originHost.toLowerCase(Locale.ROOT);
        String expected = properties.baseUrl().getHost().toLowerCase(Locale.ROOT);
        return origin.equals(expected) || origin.endsWith("." + expected);
    }

    /** 只读摘要，替代原来返回 {@code toString()} 的做法。 */
    public String describe() {
        return "acme{baseUrl=" + properties.displayBaseUrl() + ", checkLocation=" + properties.checkLocation()
                + ", loginTimeout=" + properties.loginTimeout() + ", apiKeyConfigured="
                + properties.hasApiKey() + "}";
    }
}
