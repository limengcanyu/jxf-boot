package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JJWT 原生 API 的 RS256 用法。
 *
 * 关键点：签名和验签只能用同一对密钥。原示例每次调用都重新生成密钥，
 * 导致自己签的令牌自己验不过，属于典型错误，这里用 @BeforeAll 生成一次。
 */
class JJwtRsaTest {

    private static KeyPair keyPair;

    @BeforeAll
    static void generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
    }

    private String buildToken() {
        return Jwts.builder()
                .header().add("kid", "rsa-key").and()
                .subject("alice")
                .claim("hello", "world")
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    @Test
    @DisplayName("私钥签发、公钥验签，载荷正确")
    void signsWithPrivateKeyAndVerifiesWithPublicKey() {
        Claims claims = Jwts.parser()
                .verifyWith(keyPair.getPublic())
                .build()
                .parseSignedClaims(buildToken())
                .getPayload();

        assertThat(claims.getSubject()).isEqualTo("alice");
        assertThat(claims.get("hello", String.class)).isEqualTo("world");
    }

    @Test
    @DisplayName("令牌被篡改后验签失败")
    void rejectsTamperedToken() {
        String token = buildToken();

        assertThatThrownBy(() -> Jwts.parser().verifyWith(keyPair.getPublic()).build()
                .parseSignedClaims(token + "x"))
                .isInstanceOf(JwtException.class);
    }
}
