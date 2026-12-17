package org.asura.security.web.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.asura.security.exception.AccountNotFoundException;
import org.asura.security.exception.DuplicateUsernameException;
import org.asura.security.exception.SelfLockoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.validation.BeanPropertyBindingResult;

/**
 * 错误翻译表：业务异常 → 状态码。
 *
 * <p>重点在<b>状态码选择</b>：用户名重复 409（不是 400）、找不到 404、密码错 401、
 * 禁用 403。这四者前端要给出完全不同的引导，任何一个错位都会让用户按错误的路径重试。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("用户名重复 → 409")
    void duplicateUsernameIsConflict() {
        ProblemDetail problem = handler.handleDuplicateUsername(new DuplicateUsernameException("alice"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("用户名已存在");
    }

    @Test
    @DisplayName("禁用自己 → 409（有权限，但这个组合会把后台锁死）")
    void selfLockoutIsConflict() {
        ProblemDetail problem = handler.handleSelfLockout(new SelfLockoutException("admin"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("不能禁用当前账号");
        assertThat(problem.getDetail()).contains("admin");
    }

    @Test
    @DisplayName("账号不存在 → 404")
    void accountNotFoundIsNotFound() {
        ProblemDetail problem = handler.handleAccountNotFound(new AccountNotFoundException("ghost"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("密码错 → 401，且文案不区分用户名错与密码错（防用户名枚举）")
    void badCredentialsIsUnauthorized() {
        ProblemDetail problem = handler.handleBadCredentials(new BadCredentialsException("Bad credentials"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(problem.getDetail()).isEqualTo("用户名或密码不正确");
    }

    @Test
    @DisplayName("账号禁用 → 403（凭据是对的，人被禁了）")
    void disabledIsForbidden() {
        ProblemDetail problem = handler.handleDisabled(new DisabledException("disabled"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(problem.getDetail()).isEqualTo("该账号已被禁用");
    }

    @Test
    @DisplayName("其它认证异常 → 401 兜底")
    void otherAuthenticationExceptionIsUnauthorized() {
        ProblemDetail problem = handler.handleAuthentication(new InsufficientAuthenticationException("anonymous"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(problem.getTitle()).isEqualTo("认证失败");
    }

    @Test
    @DisplayName("JSON 解析失败 → 400，保留原状态码而不是落到 500")
    void unreadableBodyIsBadRequest() {
        HttpMessageNotReadableException ex =
                new HttpMessageNotReadableException("JSON parse error", new MockHttpInputMessage(new byte[0]));

        ResponseEntity<Object> response =
                handler.handleHttpMessageNotReadable(ex, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((ProblemDetail) response.getBody()).getTitle()).isEqualTo("请求体格式错误");
    }

    @Test
    @DisplayName("字段校验失败 → 400，并逐项列出 field: message")
    void validationFailureListsFields() throws Exception {
        Method method = FormEndpoint.class.getDeclaredMethod("submit", Form.class);
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Form(), "form");
        bindingResult.rejectValue("username", "NotBlank", "用户名不能为空");
        var ex = new org.springframework.web.bind.MethodArgumentNotValidException(
                new MethodParameter(method, 0), bindingResult);

        ResponseEntity<Object> response =
                handler.handleMethodArgumentNotValid(ex, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat((List<Object>) problem.getProperties().get("errors"))
                .containsExactly("username: 用户名不能为空");
    }

    /** 仅用于构造 MethodParameter。 */
    static class FormEndpoint {
        @SuppressWarnings("unused")
        public void submit(Form form) {
        }
    }

    /** 可写 JavaBean，供 BeanPropertyBindingResult 解析字段。 */
    static class Form {
        private String username;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }
    }
}