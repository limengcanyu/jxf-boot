package org.asura.mybatisplus.druid.dynamic.datasource.web;

import org.asura.mybatisplus.druid.dynamic.datasource.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.InvalidTenantException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常处理器只接“预期内”的异常：状态码和 errors 结构都在这层定。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    /** 只为构造 MethodParameter。 */
    @SuppressWarnings("unused")
    private void accepts(String value) {
    }

    private MethodArgumentNotValidException validationException(String field, String message) throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", field, message));
        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("accepts", String.class), 0);
        return new MethodArgumentNotValidException(parameter, binding);
    }

    @Test
    @DisplayName("业务异常转成对应状态码的 problem detail")
    void mapsApiExceptionToProblemDetail() {
        ProblemDetail detail = handler.handleApiException(new UserNotFoundException(7L));

        assertThat(detail.getStatus()).isEqualTo(404);
        assertThat(detail.getTitle()).isEqualTo("Not Found");
        assertThat(detail.getDetail()).isEqualTo("用户不存在：7");
    }

    @Test
    @DisplayName("400 类异常同样保留自己的提示")
    void mapsBadRequestException() {
        ProblemDetail detail = handler.handleApiException(new InvalidTenantException("key 不合法"));

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getDetail()).isEqualTo("key 不合法");
    }

    @Test
    @DisplayName("字段错误没有默认提示时兜底成“非法值”，不能输出 null")
    void fallsBackWhenMessageMissing() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "displayName", null, false, null, null, null));
        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("accepts", String.class), 0);

        ProblemDetail detail = handler.handleValidation(new MethodArgumentNotValidException(parameter, binding));

        assertThat(detail.getProperties().get("errors").toString()).contains("displayName").contains("非法值");
    }

    @Test
    @DisplayName("字段校验失败：errors 里带字段名与提示")
    void exposesFieldErrors() throws Exception {
        ProblemDetail detail = handler.handleValidation(validationException("username", "用户名不能为空"));

        assertThat(detail.getStatus()).isEqualTo(400);
        assertThat(detail.getTitle()).isEqualTo("Bad Request");
        assertThat(detail.getProperties()).containsKey("errors");
        assertThat(detail.getProperties().get("errors").toString())
                .contains("username").contains("用户名不能为空");
    }
}
