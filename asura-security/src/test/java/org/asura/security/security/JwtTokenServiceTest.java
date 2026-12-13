package org.asura.security.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.security.config.SecurityProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 纯单元测试：不启动 Spring，直接 new 出服务。
 */
class JwtTokenServiceTest {

    private static final String SECRET = "unit-test-secret-0123456789-abcdefghijklmnopqrstuvwxyz-ABCDEFGHIJKLMNOP";
    private static final String ISSUER = "asura-security-test";

    private JwtTokenService service(Duration ttl) {
        return new JwtTokenService(new SecurityProperties(
                new SecurityProperties.Jwt(ISSUER, SECRET, ttl, Duration.ofSeconds(30)),
                new SecurityProperties.Cors(List.of("http://localhost"))));
    }

    @Test
    void issuedTokenCarriesSubjectRolesAndExpiry() {
        JwtTokenService service = service(Duration.ofMinutes(15));

        IssuedToken issued = service.issue("alice", List.of("ROLE_USER"));
        JwtToken parsed = service.parse(issued.value());

        assertThat(parsed.subject()).isEqualTo("alice");
        assertThat(parsed.roles()).containsExactly("ROLE_USER");
        // JWT 的 exp 是 NumericDate（秒级），签发时的纳秒精度会被截断，
        // 所以不能直接 equals——按秒对齐才是对的行为
        assertThat(parsed.expiresAt()).isBetween(issued.expiresAt().minusSeconds(1), issued.expiresAt());
        assertThat(parsed.tokenId()).isNotBlank();
    }

    @Test
    void expiredTokenIsRejected() {
        JwtTokenService service = service(Duration.ofSeconds(-60));

        IssuedToken issued = service.issue("alice", List.of("ROLE_USER"));

        // 负 ttl 签出的令牌立刻过期；clockSkew 只有 30 秒，兜不住 60 秒
        assertThatThrownBy(() -> service.parse(issued.value())).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        JwtTokenService issuer = service(Duration.ofMinutes(15));
        JwtTokenService verifier = new JwtTokenService(new SecurityProperties(
                new SecurityProperties.Jwt(ISSUER,
                        "another-secret-0123456789-abcdefghijklmnopqrstuvwxyz-ABCDEFGHIJKLMNOPQRSTUV",
                        Duration.ofMinutes(15), Duration.ZERO),
                new SecurityProperties.Cors(List.of())));

        IssuedToken issued = issuer.issue("alice", List.of("ROLE_USER"));

        assertThatThrownBy(() -> verifier.parse(issued.value())).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        String foreignIssuerToken = Jwts.builder()
                .issuer("some-other-service")
                .subject("alice")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .claim("roles", List.of("ROLE_ADMIN"))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(foreignIssuerToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedPayloadIsRejected() {
        JwtTokenService service = service(Duration.ofMinutes(15));
        String token = service.issue("alice", List.of("ROLE_USER")).value();
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "x." + parts[2];

        assertThatThrownBy(() -> service.parse(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenWithoutRolesClaimYieldsEmptyRoles() {
        // 外部系统（或早期版本）签发的令牌可能没有 roles claim：解析要返回空列表而不是 null，
        // 否则下游 stream 立刻 NPE，表现为"登录成功但任何接口 500"
        String token = Jwts.builder()
                .issuer(ISSUER)
                .subject("alice")
                .id("no-roles")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        JwtToken parsed = service(Duration.ofMinutes(15)).parse(token);

        assertThat(parsed.subject()).isEqualTo("alice");
        assertThat(parsed.roles()).isNotNull().isEmpty();
        assertThat(parsed.tokenId()).isEqualTo("no-roles");
    }
}