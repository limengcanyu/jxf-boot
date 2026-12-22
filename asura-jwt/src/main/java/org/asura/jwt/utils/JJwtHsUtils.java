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
 * 说明：密钥直接取 SECRET_KEY 的 UTF-8 字节，不要再做 Base64 解码——
 * 那会把普通字符串当成 Base64，长度不满足分组要求时直接抛 IllegalArgumentException。
 * HS256 要求密钥至少 32 字节，JwtConst.SECRET_KEY 已满足。
 */
public class JJwtHsUtils {

    private JJwtHsUtils() {
    }

    public static SecretKey getSecretKey() {
        return Keys.hmacShaKeyFor(JwtConst.SECRET_KEY.getBytes(StandardCharsets.UTF_8));
    }

    public static String creatJWS(Claims claims) {
        return Jwts.builder()
                .claims(claims)
                .signWith(getSecretKey(), Jwts.SIG.HS256)
                .compact();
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
        tokenEntity.requireUserId();
        TokenTtl.requireValid(ttl);
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .claim(TokenConst.TENANT_ID, tokenEntity.getTenantId())
                .claim(TokenConst.COMPANY_ID, tokenEntity.getCompanyId())
                .claim(TokenConst.USER_ID, tokenEntity.getUserId())
                .claim(TokenConst.LOGIN_UUID, tokenEntity.getLoginUUID())
                .issuedAt(Date.from(now));
        if (ttl != null) {
            builder.expiration(Date.from(now.plus(ttl)));
        }
        return builder.signWith(getSecretKey(), Jwts.SIG.HS256).compact();
    }

    /**
     * 解析并验签。签名不合法、令牌过期、格式错误都会抛 JwtException，由调用方决定如何响应，
     * 这里不做 try/catch 吞异常。
     */
    public static Claims readJWS(String jwsString) {
        return Jwts.parser()
                .verifyWith(getSecretKey())
                .build()
                .parseSignedClaims(jwsString)
                .getPayload();
    }
}