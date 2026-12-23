package org.asura.jwt.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * HS256 对称签名工具。
 *
 * 说明：密钥直接取密钥原文的 UTF-8 字节，不要再做 Base64 解码——
 * 那会把普通字符串当成 Base64，长度不满足分组要求时直接抛 IllegalArgumentException。
 * HS256 要求密钥至少 32 字节。
 *
 * <p><b>密钥从哪来</b>：无参重载用的是 {@link JwtConst#SECRET_KEY}，那把密钥写在源码里，
 * 只适合示例与测试。生产请用带 {@code secret} 参数的重载，从配置中心 / 环境变量取，
 * 并保证签发方与验证方拿到的是同一个值。
 */
public class JJwtHsUtils {

    private JJwtHsUtils() {
    }

    /**
     * 用模块内置的示例密钥派生（{@link JwtConst#SECRET_KEY}）。
     *
     * <p><b>这把密钥写在源码里，等于公开</b>——任何拿到代码的人都能签出与你一模一样的令牌。
     * 保留无参重载只是为了示例跑得起来；生产环境请用 {@link #getSecretKey(String)}
     * 从配置中心 / 环境变量取密钥。
     */
    public static SecretKey getSecretKey() {
        return getSecretKey(JwtConst.SECRET_KEY);
    }

    /**
     * 由调用方给出的密钥派生。
     *
     * @param secret 密钥原文，按 UTF-8 取字节，<b>不要</b>先做 Base64 解码
     * @throws IllegalArgumentException 密钥为空，或不足 32 字节
     */
    public static SecretKey getSecretKey(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("HS256 密钥不能为空：想用模块内置示例密钥请调无参重载");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            // 不交给 jjwt 抛 WeakKeyException：那条消息只说 "The signing key's size is ... bits"，
            // 看不出是"配置里填短了"，而这是最常见的配置错误
            throw new IllegalArgumentException(
                    "HS256 密钥至少需要 32 字节，当前 " + bytes.length + " 字节（UTF-8 计）");
        }
        return Keys.hmacShaKeyFor(bytes);
    }

    /**
     * 用模块内置密钥与默认有效期签发。
     *
     * <p><b>注意这个重载早先不写 {@code iat}/{@code exp}</b>，签出来是永不过期令牌，
     * 与 {@link #creatJWS(TokenEntity)} 的行为相反；现在两者一致。
     * 调用方自带的 {@code iat}/{@code exp} 会保留，不会被默认值覆盖。
     */
    public static String creatJWS(Claims claims) {
        return creatJWS(claims, Duration.ofMillis(JwtConst.JWT_TTL));
    }

    /**
     * @param ttl {@code claims} 自身没带 {@code exp} 时才写入的有效期；{@code null} 表示不补 {@code exp}
     * @throws IllegalArgumentException {@code ttl} 小于 1 秒
     */
    public static String creatJWS(Claims claims, Duration ttl) {
        TokenTtl.requireValid(ttl);
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .claims(claims)
                // 签发人统一由本模块写死：调用方传进来的 claims 里即使带了 iss 也会被覆盖，
                // 否则"同模块签发的令牌"这件事就没有可校验的共同特征
                .issuer(JwtConst.ISSUER);
        if (claims.getIssuedAt() == null) {
            builder.issuedAt(Date.from(now));
        }
        if (claims.getExpiration() == null && ttl != null) {
            builder.expiration(Date.from(now.plus(ttl)));
        }
        return builder.signWith(getSecretKey(), Jwts.SIG.HS256).compact();
    }

    /**
     * 用默认有效期签发：{@code iat = now}、{@code exp = now + JwtConst.JWT_TTL}。
     * <p>
     * 早期版本只放四个业务 claim，既不写 {@code iat} 也不写 {@code exp}，签出来的是<b>永不过期</b>的令牌，
     * 而 {@code JwtConst.JWT_TTL} 在整个模块里没有任何引用——常量成了摆设，令牌成了长期凭证。
     * 真要永不过期，必须在调用处显式选 {@link #creatJWS(TokenEntity, Duration)} 并传 {@code null}。
     */
    public static String creatJWS(TokenEntity tokenEntity) {
        return creatJWS(tokenEntity, Duration.ofMillis(JwtConst.JWT_TTL));
    }

    /**
     * @param ttl 有效期，必须至少 1 秒；{@code null} 表示不写 {@code exp}（永不过期，只该用在明确知道后果的场景）
     * @throws IllegalArgumentException {@code tokenEntity} 缺 {@code userId}，或 {@code ttl} 小于 1 秒
     */
    public static String creatJWS(TokenEntity tokenEntity, Duration ttl) {
        return creatJWS(tokenEntity, ttl, JwtConst.SECRET_KEY);
    }

    /**
     * 用调用方给的密钥签发。
     *
     * <p>生产环境用这个重载：密钥从配置中心 / 环境变量取，不进源码。
     *
     * @param secret HS256 密钥原文，至少 32 字节
     * @throws IllegalArgumentException {@code tokenEntity} 缺 {@code userId}、{@code ttl} 小于 1 秒、{@code secret} 不足 32 字节
     */
    public static String creatJWS(TokenEntity tokenEntity, Duration ttl, String secret) {
        tokenEntity.requireUserId();
        TokenTtl.requireValid(ttl);
        SecretKey key = getSecretKey(secret);
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .claim(TokenConst.TENANT_ID, tokenEntity.getTenantId())
                .claim(TokenConst.COMPANY_ID, tokenEntity.getCompanyId())
                .claim(TokenConst.USER_ID, tokenEntity.getUserId())
                .claim(TokenConst.LOGIN_UUID, tokenEntity.getLoginUUID())
                .issuer(JwtConst.ISSUER)
                .issuedAt(Date.from(now));
        if (ttl != null) {
            builder.expiration(Date.from(now.plus(ttl)));
        }
        return builder.signWith(key, Jwts.SIG.HS256).compact();
    }

    /**
     * 解析并验签，<b>同时要求 {@code iss} 就是本模块的签发人</b>。
     *
     * <p>签名不合法、令牌过期、格式错误、{@code iss} 缺失或不匹配都抛 JwtException，
     * 由调用方决定如何响应，这里不做 try/catch 吞异常。
     *
     * <p>为什么要校验 {@code iss}：多服务共用同一把 {@code SECRET_KEY} 时，验证方只看签名，
     * 别的服务（或任何拿到密钥的人）签的令牌一样能过——签的时候写了签发人、验的时候不看，等于没写。
     * 真正需要接受外部签发人的场景请用 {@link JwtUtils#parseJWT(String, String)} 显式给出期望值。
     */
    public static Claims readJWS(String jwsString) {
        return readJWS(jwsString, JwtConst.SECRET_KEY);
    }

    /**
     * 用调用方给的密钥验签，同样要求 {@code iss} 是本模块签发人。
     *
     * @param secret 必须与签发方一致；用错密钥抛 {@link io.jsonwebtoken.security.SignatureException}
     */
    public static Claims readJWS(String jwsString, String secret) {
        return Jwts.parser()
                .verifyWith(getSecretKey(secret))
                .requireIssuer(JwtConst.ISSUER)
                .build()
                .parseSignedClaims(jwsString)
                .getPayload();
    }
}