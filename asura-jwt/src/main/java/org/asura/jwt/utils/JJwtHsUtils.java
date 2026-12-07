package org.asura.jwt.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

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

    public static String creatJWS(TokenEntity tokenEntity) {
        return Jwts.builder()
                .claim(TokenConst.TENANT_ID, tokenEntity.getTenantId())
                .claim(TokenConst.COMPANY_ID, tokenEntity.getCompanyId())
                .claim(TokenConst.USER_ID, tokenEntity.getUserId())
                .claim(TokenConst.LOGIN_UUID, tokenEntity.getLoginUUID())
                .signWith(getSecretKey(), Jwts.SIG.HS256)
                .compact();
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
