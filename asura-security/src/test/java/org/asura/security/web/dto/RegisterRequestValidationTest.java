package org.asura.security.web.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
    void malformedEmailIsRejected() {
        assertThat(violations(new RegisterRequest("alice", "password123", "not-an-email", null)))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("email");
    }
}