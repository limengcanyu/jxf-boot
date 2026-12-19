package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.jwt.constant.JwtConst;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JJWT 原生 API 的 HS256 用法：签发、验签、以及三类失败场景。
 */
class JJwtHsTest {

    private SecretKey key() {
        return Keys.hmacShaKeyFor(JwtConst.SECRET_KEY.getBytes(StandardCharsets.UTF_8));
    }

    private String buildToken(SecretKey key) {
        return Jwts.builder()
                .header().add("kid", "myKeyId").and()
                .subject("alice")
                .claim("hello", "world")
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    @Test
    @DisplayName("签发后能验签，载荷与 header 都取得到")
    void createsAndParsesToken() {
        Jws<Claims> jws = Jwts.parser()
                .verifyWith(key())
                .build()
                .parseSignedClaims(buildToken(key()));

        assertThat(jws.getHeader().get("kid")).isEqualTo("myKeyId");
        assertThat(jws.getPayload().getSubject()).isEqualTo("alice");
        assertThat(jws.getPayload().get("hello", String.class)).isEqualTo("world");
    }

    @Test
    @DisplayName("被篡改的令牌验签失败")
    void rejectsTamperedToken() {
        String token = buildToken(key());

        assertThatThrownBy(() -> Jwts.parser().verifyWith(key()).build()
                .parseSignedClaims(token + "x"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("用另一把密钥验签失败")
    void rejectsTokenSignedWithAnotherKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "another-secret-key-for-testing-0123456789".getBytes(StandardCharsets.UTF_8));
        String token = buildToken(otherKey);

        assertThatThrownBy(() -> Jwts.parser().verifyWith(key()).build()
                .parseSignedClaims(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("过期令牌抛 ExpiredJwtException")
    void rejectsExpiredToken() {
        String token = Jwts.builder()
                .subject("alice")
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(key(), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> Jwts.parser().verifyWith(key()).build()
                .parseSignedClaims(token))
                .isInstanceOf(ExpiredJwtException.class);
    }
}
