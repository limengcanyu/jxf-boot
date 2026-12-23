package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.Jwts;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.utils.JJwtHsUtils;
import org.asura.jwt.utils.JwtUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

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
        assertThat(claims.getExpiration()).isAfter(claims.getIssuedAt());
    }

    @Test
    @DisplayName("令牌里不再有模板身份：早先硬编码的 uid/user_name=admin/nick_name 已移除")
    void noTemplateIdentityClaims() {
        Claims claims = JwtUtils.parseJWT(JwtUtils.createJWT("jwt-id-9", "rock", "alice", 60_000L));

        assertThat(claims.get("uid")).isNull();
        assertThat(claims.get("user_name")).isNull();
        assertThat(claims.get("nick_name")).isNull();
        assertThat(claims).containsOnlyKeys("jti", "iat", "iss", "sub", "exp");
    }

    @Test
    @DisplayName("带期望签发人的解析：自己的 issuer 通过，别的 issuer 被拒")
    void parseWithExpectedIssuerChecksIssuer() {
        String own = JwtUtils.createJWT("jwt-id-4", JwtConst.ISSUER, "alice", 60_000L);
        String foreign = JwtUtils.createJWT("jwt-id-5", "someone-else", "alice", 60_000L);

        assertThat(JwtUtils.parseJWT(own, JwtConst.ISSUER).getSubject()).isEqualTo("alice");
        assertThatThrownBy(() -> JwtUtils.parseJWT(foreign, JwtConst.ISSUER))
                .isInstanceOf(IncorrectClaimException.class)
                .hasMessageContaining("iss");
    }

    @Test
    @DisplayName("期望签发人传 null 也拒绝")
    void nullExpectedIssuerIsRejected() {
        String token = JwtUtils.createJWT("jwt-id-7", "rock", "alice", 60_000L);

        assertThatThrownBy(() -> JwtUtils.parseJWT(token, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expectedIssuer 不能为空");
    }

    @Test
    @DisplayName("期望签发人为空时直接拒绝，避免误用成「不校验」")
    void blankExpectedIssuerIsRejected() {
        String token = JwtUtils.createJWT("jwt-id-6", "rock", "alice", 60_000L);

        assertThatThrownBy(() -> JwtUtils.parseJWT(token, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expectedIssuer 不能为空");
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

    @Test
    @DisplayName("负 ttl 不写 exp（永不过期的令牌），解析后 expiration 为 null")
    void negativeTtlSkipsExpiration() {
        Claims claims = JwtUtils.parseJWT(JwtUtils.createJWT("jwt-id-2", "rock", "alice", -1L));

        assertThat(claims.getExpiration()).isNull();
        assertThat(claims.getIssuedAt()).isNotNull();
    }

    @Test
    @DisplayName("ttl 为 0 仍写 exp，等于签发时间——即签即过期")
    void zeroTtlWritesExpirationEqualIssuedAt() {
        String jwt = JwtUtils.createJWT("jwt-id-3", "rock", "alice", 0L);

        // 这类令牌永远解析不过，只能从异常里把 claims 取出来核对
        ExpiredJwtException expired =
                catchThrowableOfType(() -> JwtUtils.parseJWT(jwt), ExpiredJwtException.class);

        assertThat(expired.getClaims().getExpiration())
                .isEqualTo(expired.getClaims().getIssuedAt());
    }

    @Test
    @DisplayName("getSecretKey 与 JJwtHsUtils 共用同一套派生，两处签发的令牌互相认")
    void secretKeyIsSharedWithHsUtils() {
        assertThat(JwtUtils.getSecretKey().getEncoded())
                .isEqualTo(JJwtHsUtils.getSecretKey().getEncoded());

        String token = JJwtHsUtils.creatJWS(Jwts.claims().subject("alice").build());

        assertThat(JwtUtils.parseJWT(token).getSubject()).isEqualTo("alice");
    }

    @Test
    @DisplayName("签发时 issuer 为空直接拒绝：与「带期望签发人的解析」对称，避免自己签的自己验不过")
    void rejectsBlankIssuerOnCreate() {
        assertThatThrownBy(() -> JwtUtils.createJWT("jwt-id-4", null, "alice", 1000L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("issuer");
        assertThatThrownBy(() -> JwtUtils.createJWT("jwt-id-5", "   ", "alice", 1000L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("issuer");
    }

    @Test
    @DisplayName("默认构造器可用（工具类，实例化只为覆盖构造路径）")
    void isInstantiable() {
        assertThat(new JwtUtils()).isNotNull();
    }
}
