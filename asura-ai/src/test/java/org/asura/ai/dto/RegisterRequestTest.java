package org.asura.ai.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 注册请求体自身的契约：归一化发生在反序列化阶段，校验作用在归一化之后的值上。
 *
 * <p>这里要钉住的是"先 trim 再校验"这个顺序：反过来的话 {@code "  ab  "}（6 个 char）能过
 * {@code @Size(min = 3)}，落库却是 2 个字符的 {@code "ab"}。
 */
class RegisterRequestTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("用户名与邮箱 trim，密码原样保留")
    void trimsUsernameAndEmailButNotPassword() {
        RegisterRequest request = new RegisterRequest("  alice  ", " pw 123456 ", "  a@b.com  ");

        assertThat(request.username()).isEqualTo("alice");
        assertThat(request.email()).isEqualTo("a@b.com");
        assertThat(request.password()).as("密码里的空格可能是密码本身的一部分").isEqualTo(" pw 123456 ");
    }

    @Test
    @DisplayName("toUser 只带三个字段：id / role / 时间戳都为 null，由服务层决定")
    void toUserCarriesOnlyThreeFields() {
        User user = new RegisterRequest("alice", "pw123456", "a@b.com").toUser();

        assertThat(user.getUsername()).isEqualTo("alice");
        assertThat(user.getPassword()).isEqualTo("pw123456");
        assertThat(user.getEmail()).isEqualTo("a@b.com");
        assertThat(user.getId()).isNull();
        assertThat(user.getRole()).as("角色只能由服务层给").isNull();
        assertThat(user.getCreatedAt()).isNull();
    }

    @Test
    @DisplayName("trim 之后再做长度校验：「  ab  」 是 6 个 char，但落库只有 2 个")
    void sizeCheckRunsAfterTrim() {
        Set<ConstraintViolation<RegisterRequest>> violations =
                VALIDATOR.validate(new RegisterRequest("  ab  ", "pw123456", "a@b.com"));

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo("用户名长度需在 3-100 之间");
    }

    @Test
    @DisplayName("全空白的用户名被 @NotBlank 拦住——原来 isEmpty() 判不出 「   」")
    void rejectsWhitespaceOnlyUsername() {
        Set<ConstraintViolation<RegisterRequest>> violations =
                VALIDATOR.validate(new RegisterRequest("   ", "pw123456", "a@b.com"));

        // trim 成空串后同时违反 @NotBlank 与 @Size(min=3)，两条都在；哪条进 details 由
        // GlobalExceptionHandler#preferRootCause 定死为"不能为空"
        assertThat(violations).extracting(v -> v.getMessage()).contains("用户名不能为空");
    }

    @Test
    @DisplayName("邮箱格式与密码长度各自能拦住")
    void rejectsBadEmailAndShortPassword() {
        assertThat(VALIDATOR.validate(new RegisterRequest("alice", "pw123456", "not-an-email")))
                .extracting(v -> v.getMessage())
                .containsExactly("邮箱格式不正确");
        assertThat(VALIDATOR.validate(new RegisterRequest("alice", "1234567", "a@b.com")))
                .extracting(v -> v.getMessage())
                .containsExactly("密码长度需在 8-72 之间（BCrypt 只取前 72 字节）");
    }

    @Test
    @DisplayName("用户名超过 100、邮箱超过 255 在入口就拒，不等 MySQL 报 Data too long")
    void rejectsOverlongValues() {
        assertThat(VALIDATOR.validate(new RegisterRequest("z".repeat(101), "pw123456", "a@b.com")))
                .extracting(v -> v.getMessage())
                .containsExactly("用户名长度需在 3-100 之间");
        assertThat(VALIDATOR.validate(
                new RegisterRequest("alice", "pw123456", "a".repeat(250) + "@b.com")))
                .extracting(v -> v.getMessage())
                .contains("邮箱长度不能超过 255");
    }

    @Test
    @DisplayName("合法请求没有violation，且角色不会被请求体带上")
    void acceptsValidRequest() {
        assertThat(VALIDATOR.validate(new RegisterRequest("alice", "pw123456", "a@b.com"))).isEmpty();
        assertThat(new RegisterRequest("alice", "pw123456", "a@b.com").toUser().getRole())
                .isNotEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("null 字段原样保留（交给 @NotBlank 报\u201c不能为空\u201d），不在构造器里抛 NPE")
    void nullValuesSurviveTrim() {
        RegisterRequest request = new RegisterRequest(null, "pw123456", null);

        assertThat(request.username()).isNull();
        assertThat(request.email()).isNull();
        assertThat(VALIDATOR.validate(request)).hasSize(2);
    }
}
