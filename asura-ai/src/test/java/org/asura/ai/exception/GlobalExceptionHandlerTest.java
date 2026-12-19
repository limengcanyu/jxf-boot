package org.asura.ai.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局异常映射，不启 Spring。
 *
 * <p>这些状态码是前端统一拦截器的契约：401 会踢回登录页，400 提示错误文案，500 弹通用提示。
 * 映射错一个，前端行为就跟着错一片。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @SuppressWarnings("unused")
    private void sample(String arg) {
    }

    @Test
    @DisplayName("业务运行时异常映射成 400，并把原始文案透出来")
    void runtimeExceptionBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleRuntimeException(new RuntimeException("用户名已存在"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody())
                .containsEntry("error", "用户名已存在")
                .containsEntry("status", 400);
    }

    @Test
    @DisplayName("密码错误映射成 401，且不把底层异常细节透给前端")
    void badCredentialsBecomesUnauthorized() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleBadCredentialsException(new BadCredentialsException("Bad credentials: rock"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(res.getBody())
                .containsEntry("error", "用户名或密码错误")
                .containsEntry("status", 401);
        assertThat(String.valueOf(res.getBody())).doesNotContain("rock");
    }

    @Test
    @DisplayName("参数校验失败：400，details 里是字段名到提示的映射")
    void validationFailureListsFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "username", "不能为空"));
        binding.addError(new FieldError("request", "email", "格式不对"));
        MethodParameter param = new MethodParameter(
                GlobalExceptionHandlerTest.class.getDeclaredMethod("sample", String.class), 0);

        ResponseEntity<Map<String, Object>> res =
                handler.handleValidationException(new MethodArgumentNotValidException(param, binding));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "参数校验失败").containsEntry("status", 400);
        @SuppressWarnings("unchecked")
        Map<String, String> details = (Map<String, String>) res.getBody().get("details");
        assertThat(details).containsEntry("username", "不能为空").containsEntry("email", "格式不对");
    }

    @Test
    @DisplayName("上传超限映射成 400 并给出可读文案")
    void maxUploadSizeBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleMaxUploadSizeExceededException(new MaxUploadSizeExceededException(1024));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody())
                .containsEntry("error", "上传文件大小超过限制")
                .containsEntry("status", 400);
    }

    @Test
    @DisplayName("兜底异常映射成 500，不泄漏内部信息")
    void unexpectedExceptionBecomesInternalError() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleException(new Exception("connection refused: db:5432"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(res.getBody())
                .containsEntry("error", "系统内部错误")
                .containsEntry("status", 500);
        assertThat(String.valueOf(res.getBody())).doesNotContain("5432");
    }
}