package org.asura.security;

import org.asura.security.testsupport.SecurityTestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import org.asura.test.container.AbstractMySQLIntegrationTest;

/**
 * 登录与注册。
 * <p>
 * 期望的状态码全部来自真实链路：认证异常由 {@code ApiExceptionHandler} 翻译，
 * 不经过 Spring Security 的默认 403。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthIT extends AbstractMySQLIntegrationTest {

    @LocalServerPort
    private int port;

    private SecurityTestClient client;

    @BeforeEach
    void setUp() {
        client = new SecurityTestClient(port);
    }

    @AfterEach
    void tearDown() {
        // 每个用例都重建客户端，避免测试之间共享状态
        client = null;
    }

    @Test
    void loginReturnsTokenWithRoles() {
        var result = client.post("/api/auth/login", """
                {"username":"alice","password":"password123"}""");

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.contentType()).contains("application/json");

        var json = result.json();
        assertThat(json.get("accessToken").asString()).isNotBlank();
        assertThat(json.get("tokenType").asString()).isEqualTo("Bearer");
        assertThat(json.get("username").asString()).isEqualTo("alice");
        // 只应有 ROLE_ 开头的角色：Spring Security 7 会额外塞一个 FACTOR_PASSWORD 权限，
        // 不过滤就会跟着写进令牌
        assertThat(json.get("roles")).hasSize(1);
        assertThat(json.get("roles").get(0).asString()).isEqualTo("ROLE_USER");
        // 过期时间必须给出，前端才能提前刷新
        assertThat(json.get("expiresAt").asString()).isNotBlank();
        // 令牌形如 header.payload.signature
        assertThat(json.get("accessToken").asString().split("\\.")).hasSize(3);
    }

    @Test
    void wrongPasswordIsRejectedAsUnauthorizedWithoutLeakingUserExistence() {
        var wrongPassword = client.post("/api/auth/login", """
                {"username":"alice","password":"not-my-password"}""");
        var unknownUser = client.post("/api/auth/login", """
                {"username":"nobody-here","password":"password123"}""");

        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(wrongPassword.json().get("title").asString()).isEqualTo("登录失败");
        assertThat(unknownUser.status()).isEqualTo(401);
        // 两种失败必须回一模一样的话，否则接口就成了用户名枚举器
        assertThat(unknownUser.json().get("detail").asString())
                .isEqualTo(wrongPassword.json().get("detail").asString());
    }

    @Test
    void disabledAccountIsForbiddenNotUnauthorized() {
        var result = client.post("/api/auth/login", """
                {"username":"bob","password":"password123"}""");

        assertThat(result.status()).isEqualTo(403);
        assertThat(result.json().get("title").asString()).isEqualTo("账号不可用");
    }

    @Test
    void loginWithBlankUsernameReturnsValidationErrors() {
        var result = client.post("/api/auth/login", """
                {"username":"","password":""}""");

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.json().get("title").asString()).isEqualTo("参数校验失败");
        assertThat(result.json().get("errors").size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void registerCreatesUserWithDefaultRoleAndCanLogin() {
        String username = "newcomer" + System.nanoTime();

        var register = client.post("/api/auth/register", SecurityTestClient.jsonBody(Map.of(
                "username", username,
                "password", "password123",
                "email", username + "@example.com",
                "fullName", "New Comer")));

        assertThat(register.status()).isEqualTo(201);
        assertThat(register.json().get("roles").get(0).asString()).isEqualTo("ROLE_USER");
        // 响应里绝不能出现密码哈希
        assertThat(register.body()).doesNotContain("password");

        String token = client.login(username, "password123");
        assertThat(token).isNotBlank();

        // 注册后能立刻带上 ROLE_USER 访问自己的资料（证明角色确实授上了）
        var me = client.get("/api/users/" + username, token);
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.json().get("username").asString()).isEqualTo(username);
    }

    @Test
    void duplicateUsernameReturnsConflict() {
        var result = client.post("/api/auth/register", """
                {"username":"alice","password":"password123"}""");

        assertThat(result.status()).isEqualTo(409);
        assertThat(result.json().get("title").asString()).isEqualTo("用户名已存在");
    }

    @Test
    void weakPasswordReturnsValidationErrors() {
        var result = client.post("/api/auth/register", """
                {"username":"shortpw","password":"123"}""");

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.body()).contains("password");
    }

    @Test
    void passwordOver72BytesReturnsBadRequestNotServerError() {
        // 64 个汉字 = 192 字节，能过 @Size(max = 64) 的字符校验；
        // 修前会一路走到 BCryptPasswordEncoder.encode，抛
        // "password cannot be more than 72 bytes" 变成 500。
        String password = "密".repeat(64);
        var result = client.post("/api/auth/register", """
                {"username":"toolongpw","password":"%s"}""".formatted(password));

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.body()).contains("72 字节");
    }

    @Test
    void malformedJsonReturnsBadRequestNotServerError() {
        var result = client.post("/api/auth/login", "{\"username\": ");

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.json().get("title").asString()).isEqualTo("请求体格式错误");
    }
}