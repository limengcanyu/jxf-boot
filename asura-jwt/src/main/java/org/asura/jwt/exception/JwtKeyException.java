package org.asura.jwt.exception;

/**
 * 密钥材料不可用：Base64 解不开、不是 X.509 / PKCS#8 结构、或者根本不是 RSA 密钥。
 * <p>
 * <b>为什么不继承 {@code JwtException}</b>：这两类错的处理方式完全不同。令牌非法（签名不对、过期）
 * 是客户端的问题，该回 401；密钥坏了是服务端配置的问题，该回 500 并发告警。混在一起的话，
 * 鉴权过滤器很容易把"公钥配错了"当成"这张令牌无效"，于是所有人静默降级成匿名访问——
 * 配置错误变成安全漏洞，是这类工具库最典型的翻车方式。
 */
public class JwtKeyException extends IllegalStateException {

    public JwtKeyException(String message) {
        super(message);
    }

    public JwtKeyException(String message, Throwable cause) {
        super(message, cause);
    }
}