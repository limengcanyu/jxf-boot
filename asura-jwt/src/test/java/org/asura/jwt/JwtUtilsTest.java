package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import org.asura.jwt.utils.JwtUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 旧版 JwtUtils 的兼容性验证：密钥派生改为复用 JJwtHsUtils 后，签发/解析仍然可用。
 */
class JwtUtilsTest {

    @Test
    @DisplayName("createJWT 生成的令牌能被 parseJWT 解析，标准声明与自定义声明都在")
    void createAndParse() {
        String jwt = JwtUtils.createJWT("jwt-id-1", "rock", "alice", 60_000L);

        Claims claims = JwtUtils.parseJWT(jwt);

        assertThat(claims.getId()).isEqualTo("jwt-id-1");
        assertThat(claims.getIssuer()).isEqualTo("rock");
        assertThat(claims.getSubject()).isEqualTo("alice");
        assertThat(claims.get("user_name", String.class)).isEqualTo("admin");
        assertThat(claims.getExpiration()).isAfter(claims.getIssuedAt());
    }

    @Test
    @DisplayName("过期令牌解析抛 ExpiredJwtException")
    void parseExpired() {
        // createJWT 对负 ttl 不写 exp（ttlMillis >= 0 才设置），这里直接构造一个已过期的令牌
        String expired = Jwts.builder()
                .subject("alice")
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(JwtUtils.getSecretKey(), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JwtUtils.parseJWT(expired))
                .isInstanceOf(ExpiredJwtException.class);
    }
}
