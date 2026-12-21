package org.asura.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.security.config.SecurityProperties;
import org.asura.security.testsupport.SecurityTestClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import org.asura.test.container.AbstractMySQLIntegrationTest;

/**
 * 授权：URL 级规则（/api/admin/**）+ 方法级规则（@PreAuthorize）。
 * <p>
 * 401 与 403 必须能区分：401 是"你是谁不知道"，403 是"知道你是谁但不许"。
 * 这条区分一错，前端就无法决定"去登录"还是"提示无权限"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthorizationIT extends AbstractMySQLIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private SecurityProperties properties;

    private SecurityTestClient client;
    private String aliceToken;

    @BeforeEach
    void setUp() {
        client = new SecurityTestClient(port);
        aliceToken = client.login("alice", "password123");
    }

    @Test
    void requestWithoutTokenIsUnauthorizedWithChallengeHeader() {
        var result = client.get("/api/auth/me");

        assertThat(result.status()).isEqualTo(401);
        assertThat(result.contentType()).contains("application/problem+json");
        assertThat(result.header("WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(result.json().get("title").asString()).isEqualTo("未认证");
    }

    @Test
    void malformedTokenIsUnauthorizedWithInvalidTokenReason() {
        var result = client.get("/api/auth/me", "not-a-jwt");

        assertThat(result.status()).isEqualTo(401);
        assertThat(result.header("WWW-Authenticate")).contains("invalid_token");
        assertThat(result.json().get("title").asString()).isEqualTo("凭据无效");
    }

    @Test
    void expiredTokenIsUnauthorizedWithExpiredReason() {
        // 用同一把密钥签一个已过期的令牌：前端要拿到"过期"而不是"无效"，才知道该去刷新
        String expired = Jwts.builder()
                .issuer(properties.jwt().issuer())
                .subject("alice")
                .issuedAt(Date.from(Instant.now().minus(Duration.ofHours(2))))
                .expiration(Date.from(Instant.now().minus(Duration.ofHours(1))))
                .claim("roles", List.of("ROLE_USER"))
                .signWith(Keys.hmacShaKeyFor(properties.jwt().secret().getBytes(StandardCharsets.UTF_8)),
                        Jwts.SIG.HS512)
                .compact();

        var result = client.get("/api/auth/me", expired);

        assertThat(result.status()).isEqualTo(401);
        assertThat(result.json().get("title").asString()).isEqualTo("凭据已过期");
    }

    @Test
    void authenticatedUserCanReadOwnProfileWithRoles() {
        var result = client.get("/api/users/alice", aliceToken);

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.json().get("username").asString()).isEqualTo("alice");
        assertThat(result.json().get("roles").get(0).asString()).isEqualTo("ROLE_USER");
        assertThat(result.body()).doesNotContain("password");
    }

    @Test
    void authenticatedUserCannotReadAnotherProfile() {
        // 这一条同时证明了 @EnableMethodSecurity 生效：删掉它，这里会变成 200
        var result = client.get("/api/users/admin", aliceToken);

        assertThat(result.status()).isEqualTo(403);
        assertThat(result.json().get("title").asString()).isEqualTo("权限不足");
    }

    @Test
    void userTokenCannotReachAdminEndpoint() {
        var result = client.get("/api/admin/users", aliceToken);

        assertThat(result.status()).isEqualTo(403);
    }

    @Test
    void adminTokenCanListUsers() {
        String adminToken = client.login("admin", "password123");

        // 列表接口挂在 /api/users，靠 @PreAuthorize 限管理员；
        // /api/admin/** 只放"写操作"，两条规则各管一段
        var list = client.get("/api/users", adminToken);

        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).contains("alice").contains("admin");

        var someone = client.get("/api/users/alice", adminToken);
        assertThat(someone.status()).isEqualTo(200);
    }

    @Test
    void disabledAccountCannotUsePreviouslyIssuedToken() {
        // 说明边界：禁用只影响"再次登录"，已签发的令牌在过期前仍然有效。
        // 这里刻意断言现状，避免读者误以为禁用能立即踢人下线。
        String bobToken;
        var adminToken = client.login("admin", "password123");

        client.put("/api/admin/users/bob/enabled", "{\"enabled\":true}", adminToken);
        bobToken = client.login("bob", "password123");
        assertThat(bobToken).isNotBlank();

        var afterDisable = client.put("/api/admin/users/bob/enabled", "{\"enabled\":false}", adminToken);
        assertThat(afterDisable.status()).isEqualTo(200);
        assertThat(afterDisable.json().get("enabled").asBoolean()).isFalse();

        assertThat(client.get("/api/auth/me", bobToken).status()).isEqualTo(200);
        assertThat(client.post("/api/auth/login", """
                {"username":"bob","password":"password123"}""").status()).isEqualTo(403);

        // 复原，避免影响同一上下文的其它用例
        client.put("/api/admin/users/bob/enabled", "{\"enabled\":false}", adminToken);
    }

    @Test
    void selfLockoutCheckIgnoresUsernameCase() {
        // 库里的用户名比较是大小写不敏感的：PUT /api/admin/users/ADMIN/enabled 改的就是 admin 本人。
        // 用 equals 直接比较时这条实测 200 —— 自锁保护被一句大小写绕过，最后一个 ADMIN 被禁，系统锁死。
        var adminToken = client.login("admin", "password123");

        var result = client.put("/api/admin/users/ADMIN/enabled", "{\"enabled\":false}", adminToken);

        assertThat(result.status()).isEqualTo(409);
        assertThat(result.json().get("title").asString()).isEqualTo("不能禁用当前账号");
        assertThat(client.login("admin", "password123")).isNotBlank();
    }

    @Test
    void userCanReadOwnProfileInAnyCase() {
        // 同一个人、同一个账号，换个大小写就该还是 200：库里 ALICE 与 alice 命中同一条记录。
        // 改前 @PreAuthorize 用 #username == authentication.name，这里会 403。
        var result = client.get("/api/users/ALICE", aliceToken);

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.json().get("username").asString()).isEqualTo("alice");
    }

    @Test
    void adminCannotDisableItself() {
        // 管理端只有 ADMIN 能进：禁掉最后一个 ADMIN 之后没有接口能改回来，只能进库手工 UPDATE。
        // 这条用例守住那个 409 —— 删掉检查，它就会变成 200，然后整套 admin 接口当场锁死。
        var adminToken = client.login("admin", "password123");

        var result = client.put("/api/admin/users/admin/enabled", "{\"enabled\":false}", adminToken);

        assertThat(result.status()).isEqualTo(409);
        assertThat(result.json().get("title").asString()).isEqualTo("不能禁用当前账号");

        // 账号没被动过，还能继续登录
        assertThat(client.login("admin", "password123")).isNotBlank();
        assertThat(client.get("/api/users", adminToken).status()).isEqualTo(200);
    }
}