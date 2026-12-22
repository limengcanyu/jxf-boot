package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.utils.JJwtHsUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JJwtHsUtils 的签发/解析往返。
 */
class JJwtHsUtilsTest {

    private TokenEntity tokenEntity() {
        return TokenEntity.builder()
                .tenantId("tenant-1")
                .companyId("company-1")
                .userId("user-1")
                .loginUUID("login-uuid")
                .build();
    }

    @Test
    @DisplayName("TokenEntity 签发后能原样解析出四个业务字段")
    void roundTripTokenEntity() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity()));

        assertThat(claims.get(TokenConst.TENANT_ID, String.class)).isEqualTo("tenant-1");
        assertThat(claims.get(TokenConst.COMPANY_ID, String.class)).isEqualTo("company-1");
        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
        assertThat(claims.get(TokenConst.LOGIN_UUID, String.class)).isEqualTo("login-uuid");
    }

    @Test
    @DisplayName("已有 Claims 签发后能解析出相同内容")
    void roundTripClaims() {
        Claims source = Jwts.claims().subject("alice").add("hello", "world").build();

        Claims parsed = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(source));

        assertThat(parsed.getSubject()).isEqualTo("alice");
        assertThat(parsed.get("hello", String.class)).isEqualTo("world");
    }

    @Test
    @DisplayName("篡改令牌抛 JwtException，不再返回 null")
    void rejectsTamperedToken() {
        String token = JJwtHsUtils.creatJWS(tokenEntity());

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token + "x"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("过期令牌抛 ExpiredJwtException")
    void rejectsExpiredToken() {
        String token = Jwts.builder()
                .subject("alice")
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(JJwtHsUtils.getSecretKey(), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("换了密钥签的令牌验不过——密钥不能被替换成任意串")
    void rejectsTokenSignedWithAnotherKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "AnotherSecretKeyAnotherSecretKeyAnotherSecretKey".getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .claim(TokenConst.USER_ID, "user-1")
                .signWith(otherKey, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    @DisplayName("RS256 令牌送到 HS256 解析器被拒（算法混淆防护）")
    void rejectsRsaToken() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String token = Jwts.builder()
                .claim(TokenConst.USER_ID, "user-1")
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("默认签发带 iat/exp，有效期就是 JwtConst.JWT_TTL——不再签出永不过期的令牌")
    void defaultSigningWritesExpiration() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity()));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNotNull();
        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime())
                .isEqualTo(JwtConst.JWT_TTL);
    }

    @Test
    @DisplayName("显式传 null ttl 才不写 exp：永不过期必须是明确选择，不是默认行为")
    void nullTtlSkipsExpiration() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity(), null));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNull();
    }

    @Test
    @DisplayName("负 ttl 在签发入口就被拒：签一张当场过期的令牌不如直接报错")
    void negativeTtlIsRejected() {
        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("令牌有效期必须至少 1000ms");
    }

    @Test
    @DisplayName("ttl=0 同样被拒（即签即过期的令牌没有任何用处）")
    void zeroTtlIsRejected() {
        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(tokenEntity(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("1 秒是最短可用有效期，可以签发")
    void oneSecondTtlIsAccepted() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofSeconds(1)));

        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("缺 userId 不签发：令牌里没有主体，验签能过但做不了授权")
    void signingWithoutUserIdIsRejected() {
        TokenEntity noUser = TokenEntity.builder().tenantId("tenant-1").build();

        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(noUser))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");
    }

    @Test
    @DisplayName("空白的 userId 也算缺失")
    void signingWithBlankUserIdIsRejected() {
        TokenEntity blankUser = TokenEntity.builder().userId("   ").build();

        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(blankUser))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("只给 userId 也能签发，其余 claim 缺失时不会写进令牌（读回来是 null，不报错）")
    void missingOptionalClaimsAreSimplyAbsent() {
        Claims claims = JJwtHsUtils.readJWS(
                JJwtHsUtils.creatJWS(TokenEntity.builder().userId("user-1").build()));

        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
        assertThat(claims.get(TokenConst.TENANT_ID, String.class)).isNull();
        assertThat(claims).containsKeys("iat", "exp");
        assertThat(claims.size()).isEqualTo(3);
    }
}
