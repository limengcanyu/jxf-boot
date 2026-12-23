package org.asura.security.web.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 纯单元测试：直接跑 Bean Validation，不需要 Spring 上下文。
 * <p>
 * 校验规则值得单独测的原因：它是最容易被"改字段名时顺手改了规则"悄悄破坏的一层，
 * 而接口层测试通常只覆盖一两条，剩下的规则没人看。
 */
class RegisterRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private Set<ConstraintViolation<RegisterRequest>> violations(RegisterRequest request) {
        return validator.validate(request);
    }

    @Test
    void validRequestPasses() {
        assertThat(violations(new RegisterRequest("alice", "password123", "alice@example.com", "Alice"))).isEmpty();
    }

    @Test
    void blankUsernameIsRejected() {
        assertThat(violations(new RegisterRequest("", "password123", null, null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("username");
    }

    @Test
    void usernameWithIllegalCharactersIsRejected() {
        assertThat(violations(new RegisterRequest("al ice!", "password123", null, null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("username");
    }

    @Test
    void shortPasswordIsRejected() {
        assertThat(violations(new RegisterRequest("alice", "1234567", null, null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("password");
    }

    @Test
    void passwordAtExactly72BytesPasses() {
        // 24 个汉字 = 72 字节，正好是 BCrypt 的边界，必须放行
        String password = "密".repeat(24);
        assertThat(password.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat(violations(new RegisterRequest("alice", password, null, null))).isEmpty();
    }

    @Test
    void passwordOver72BytesIsRejectedEvenIfCharacterCountIsLegal() {
        // 25 个汉字 = 75 字节：字符数远小于 64，但字节数超了 → 必须在入口拒掉
        String password = "密".repeat(25);
        assertThat(password.getBytes(StandardCharsets.UTF_8)).hasSize(75);
        assertThat(violations(new RegisterRequest("alice", password, null, null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("passwordWithinBcryptByteLimit");
    }

    @Test
    void sixtyFourChineseCharactersAreRejected() {
        // 这一条是缺陷的原始形态：64 个汉字满足 @Size(max = 64)，
        // 但 192 字节，交给 BCryptPasswordEncoder.encode 会抛 IllegalArgumentException（500）
        String password = "密".repeat(64);
        assertThat(password).hasSize(64);
        assertThat(password.getBytes(StandardCharsets.UTF_8)).hasSize(192);
        assertThat(violations(new RegisterRequest("alice", password, null, null)))
                .extracting(v -> v.getMessage())
                .anyMatch(message -> message.contains("72 字节"));
    }

    @Test
    void nullPasswordReportsOnlyNotBlank() {
        // 密码为 null 时字节校验必须短路为通过，只留 @NotBlank 一条——
        // 否则前端会同时收到"密码不能为空"和"密码超过 72 字节"两条互相矛盾的提示
        assertThat(violations(new RegisterRequest("alice", null, null, null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("password")
                .doesNotContain("passwordWithinBcryptByteLimit");
    }

    @Test
    void malformedEmailIsRejected() {
        assertThat(violations(new RegisterRequest("alice", "password123", "not-an-email", null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("email");
    }
}