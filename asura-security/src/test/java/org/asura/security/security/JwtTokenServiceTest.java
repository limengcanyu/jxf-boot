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
        JwtTokenService service = service(Duration.ofMinutes(15));

        // 不能再用"负 ttl"造过期令牌：ttl 现在有启动期校验（负数/毫秒级一律拒绝）。
        // 直接签一个五分鐘前就过期的令牌，clockSkew 30 秒兜不住。
        String expired = Jwts.builder()
                .issuer(ISSUER)
                .subject("alice")
                .id("expired")
                .issuedAt(Date.from(Instant.now().minus(Duration.ofMinutes(10))))
                .expiration(Date.from(Instant.now().minus(Duration.ofMinutes(5))))
                .claim("roles", List.of("ROLE_USER"))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service.parse(expired)).isInstanceOf(ExpiredJwtException.class);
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
    @Test
    void tokenWithoutExpiryIsRejectedAsMalformed() {
        // exp 是可选 claim：JJWT 只校验"有则合法"。缺 exp 时老实现直接 .toInstant() NPE，
        // 过滤器只 catch JwtException，NPE 穿透成 500——真实端口复现过。
        String noExp = Jwts.builder()
                .issuer(ISSUER)
                .subject("alice")
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(noExp))
                .isInstanceOf(io.jsonwebtoken.MalformedJwtException.class)
                .hasMessageContaining("exp");
    }

    @Test
    void tokenWithoutSubjectIsRejectedAsMalformed() {
        // 缺 sub 的老表现更坏：认证能建成（AuthenticatedUser(null, [])），
        // 之后所有授权判断失败，客户端拿到 403「权限不足」，看起来像越权而不是坏令牌
        String noSub = Jwts.builder()
                .issuer(ISSUER)
                .id("no-sub")
                .expiration(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(noSub))
                .isInstanceOf(io.jsonwebtoken.MalformedJwtException.class)
                .hasMessageContaining("sub");
    }

    @Test
    void whitespaceOnlySubjectIsRejectedAsMalformed() throws Exception {
        // Jwts.builder().subject(" ") 序列化后取值会变成 null；手工拼一个 payload 里真的带空白的令牌，
        // 验证"外部签发方塞空白 sub"的令牌会被拒（实测 JJWT 在解析阶段就抛 MalformedJwtException）
        String header = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"HS512\"}".getBytes(StandardCharsets.UTF_8));
        String payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"iss\":\"" + ISSUER + "\",\"sub\":\"   \",\"exp\":"
                        + (Instant.now().getEpochSecond() + 300) + "}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + payload;
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA512");
        mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        String signature = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(signingInput + "." + signature))
                .isInstanceOf(io.jsonwebtoken.MalformedJwtException.class)
                .hasMessageContaining("sub");
    }

    @Test
    void emptySubjectIsRejectedAsMalformed() {
        String emptySub = Jwts.builder()
                .issuer(ISSUER)
                .subject("")
                .expiration(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(emptySub))
                .isInstanceOf(io.jsonwebtoken.MalformedJwtException.class);
    }

    @Test
    void blankSubjectIsRejectedAsMalformed() {
        String blankSub = Jwts.builder()
                .issuer(ISSUER)
                .subject(" ")
                .expiration(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> service(Duration.ofMinutes(15)).parse(blankSub))
                .isInstanceOf(io.jsonwebtoken.MalformedJwtException.class);
    }
}
