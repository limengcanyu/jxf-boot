package org.asura.postgresql.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.sql.SQLException;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.EmployeeNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * 异常出口本身的契约：状态码、title、detail 兜底文案。
 *
 * <p>单独 new 出来测，不走 MVC——这里要验证的是"映射表"，交给 {@code CompanyControllerTest}
 * 去验证"这条映射真的被容器用上了"。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("找不到资源 → 404，detail 用异常 message")
    void notFound() {
        ProblemDetail company = handler.handleNotFound(new CompanyNotFoundException(1L));
        assertThat(company.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(company.getTitle()).isEqualTo("资源不存在");
        assertThat(company.getDetail()).contains("1");

        ProblemDetail employee = handler.handleNotFound(new EmployeeNotFoundException(2L));
        assertThat(employee.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("冲突类 → 409")
    void conflict() {
        assertThat(handler.handleConflict(new CompanyHasEmployeesException(1L, 3L)).getStatus())
                .isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(handler.handleConflict(new OptimisticLockConflictException(1L, 7)).getStatus())
                .isEqualTo(HttpStatus.CONFLICT.value());
    }

    @Test
    @DisplayName("唯一键冲突 → 409，且不把数据库原始报错回给前端（只写日志）")
    void duplicateKey() {
        ProblemDetail problem = handler.handleDuplicateKey(
                new DuplicateKeyException("duplicate key value violates unique constraint \"uk_company_name\"",
                        new SQLException("duplicate key value ...")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("数据重复");
        assertThat(problem.getDetail()).isEqualTo("同名记录已存在");
        assertThat(problem.getDetail()).doesNotContain("uk_company_name");
    }

    @Test
    @DisplayName("字段校验失败 → 400，多个字段错误用 \" ; \" 拼接且顺序稳定")
    void validationJoinsFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "name", "公司名称不能为空"));
        binding.addError(new FieldError("request", "salaryBudget", "薪酬预算不能为负"));

        ProblemDetail problem = handler.handleValidation(validationException(binding));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("name: 公司名称不能为空; salaryBudget: 薪酬预算不能为负");
    }

    @Test
    @DisplayName("没有字段错误时 detail 兜底为“参数不合法”，不会是 null")
    void validationWithoutFieldErrors() throws Exception {
        ProblemDetail problem = handler.handleValidation(
                validationException(new BeanPropertyBindingResult(new Object(), "request")));

        assertThat(problem.getDetail()).isEqualTo("参数不合法");
    }

    @Test
    @DisplayName("缺必填参数 → 400，detail 指出是哪个参数")
    void missingParameter() {
        ProblemDetail problem = handler.handleBadRequest(
                new org.springframework.web.bind.MissingServletRequestParameterException("page", "long"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("缺少必填参数: page");
    }

    @Test
    @DisplayName("参数类型不对 → 400，detail 指出参数名")
    void typeMismatch() {
        ProblemDetail problem = handler.handleBadRequest(
                new org.springframework.web.method.annotation.MethodArgumentTypeMismatchException(
                        "abc", Long.class, "page", null, null));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("参数类型不正确: page");
    }

    @Test
    @DisplayName("坏 JSON → 400，detail 是固定文案（不把解析器内部信息回给前端）")
    void unreadableBody() {
        ProblemDetail problem = handler.handleBadRequest(
                new org.springframework.http.converter.HttpMessageNotReadableException(
                        "JSON parse error: Unexpected character", null, null));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求体格式不正确");
    }

    @Test
    @DisplayName("未预期异常 → 500，且 detail 固定，不泄露堆栈/类名")
    void unexpected() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("数据库连不上 host=10.0.0.1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).isEqualTo("请稍后重试或联系管理员");
        assertThat(problem.getDetail()).doesNotContain("10.0.0.1");
    }

    @Test
    @DisplayName("数据约束不满足（列宽/非空/外键）→ 400，不是 500")
    void dataIntegrityViolation() {
        // DuplicateKeyException 是它的子类，走的是上面那条 409 映射；这里验的是"其余约束违反"
        ProblemDetail problem = handler.handleDataIntegrity(
                new org.springframework.dao.DataIntegrityViolationException("value too long for type character varying(100)",
                        new SQLException("value too long for type character varying(100)")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("数据不满足约束");
        assertThat(problem.getDetail()).doesNotContain("character varying");
    }

    @Test
    @DisplayName("MVC 自己的客户端错误（405 方法不支持）保持原状态码，不被兜底改写成 500")
    void keepsFrameworkClientErrors() {
        ProblemDetail problem = handler.handleUnexpected(
                new org.springframework.web.HttpRequestMethodNotSupportedException("PATCH"));

        assertThat(problem.getStatus()).isEqualTo(org.springframework.http.HttpStatus.METHOD_NOT_ALLOWED.value());
    }

    @Test
    @DisplayName("5xx 的框架异常仍然按 500 处理（只透传 4xx，别把真故障洗成客户端错误）")
    void keepsServerErrorsAsFiveHundred() {
        ProblemDetail problem = handler.handleUnexpected(
                new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "db down"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).doesNotContain("db down");
    }

    @Test
    @DisplayName("方法参数校验：拿不到参数名（如容器元素）时只留约束消息，不留一个 null:")
    void methodValidationDetailWithoutParameterName() {
        var result = org.mockito.Mockito.mock(org.springframework.validation.method.ParameterValidationResult.class);
        org.mockito.Mockito.when(result.getMethodParameter()).thenReturn(null);
        org.mockito.Mockito.when(result.getResolvableErrors()).thenReturn(java.util.List.of(
                new org.springframework.context.support.DefaultMessageSourceResolvable(null, null, "公司名称不能为空")));

        HandlerMethodValidationException e = org.mockito.Mockito.mock(HandlerMethodValidationException.class);
        org.mockito.Mockito.when(e.getParameterValidationResults()).thenReturn(java.util.List.of(result));

        assertThat(handler.handleMethodValidation(e).getDetail()).isEqualTo("公司名称不能为空");
    }

    @Test
    @DisplayName("方法参数校验：约束没有消息时用兜底文案，不返回 null")
    void methodValidationWithoutMessageFallsBack() {
        var error = org.mockito.Mockito.mock(org.springframework.context.MessageSourceResolvable.class);
        var result = org.mockito.Mockito.mock(org.springframework.validation.method.ParameterValidationResult.class);
        org.mockito.Mockito.when(result.getMethodParameter()).thenReturn(null);
        org.mockito.Mockito.when(result.getResolvableErrors()).thenReturn(java.util.List.of(error));
        HandlerMethodValidationException e = org.mockito.Mockito.mock(HandlerMethodValidationException.class);
        org.mockito.Mockito.when(e.getParameterValidationResults()).thenReturn(java.util.List.of(result));

        assertThat(handler.handleMethodValidation(e).getDetail()).isEqualTo("参数不合法");
    }

    @Test
    @DisplayName("方法参数校验：拿不到任何结果时给兜底文案")
    void methodValidationWithoutResultsFallsBack() {
        HandlerMethodValidationException e = org.mockito.Mockito.mock(HandlerMethodValidationException.class);
        org.mockito.Mockito.when(e.getParameterValidationResults()).thenReturn(java.util.List.of());

        ProblemDetail problem = handler.handleMethodValidation(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("参数不合法");
    }

    @Test
    @DisplayName("异常没有 message 时 detail 回落成 title，不能返回 null detail")
    void nullMessageFallsBackToTitle() {
        RuntimeException noMessage = org.mockito.Mockito.mock(RuntimeException.class);
        org.mockito.Mockito.when(noMessage.getMessage()).thenReturn(null);

        ProblemDetail problem = handler.handleNotFound(noMessage);

        assertThat(problem.getDetail()).isEqualTo("资源不存在");
    }

    private static MethodArgumentNotValidException validationException(BeanPropertyBindingResult binding)
            throws NoSuchMethodException {
        Method method = ApiExceptionHandlerTest.class.getDeclaredMethod("target", String.class);
        MethodParameter parameter = new MethodParameter(method, 0);
        return new MethodArgumentNotValidException(parameter, binding);
    }

    @SuppressWarnings("unused")
    private void target(String ignored) {
        // 仅用于构造 MethodParameter
    }

    @Test
    @DisplayName("路径不存在 → 404，中文 title 且带完整路径（不是 Spring 的英文 detail）")
    void noResource() {
        ProblemDetail problem = handler.handleNoResource(new org.springframework.web.servlet.resource
                .NoResourceFoundException(org.springframework.http.HttpMethod.GET,
                "No static resource no-such.", "no-such"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("路径不存在");
        assertThat(problem.getDetail()).isEqualTo("路径不存在: /no-such");
    }

    @Test
    @DisplayName("方法不支持 → 405，中文 title 且列出支持的方法")
    void methodNotSupported() {
        // 单参构造器不带支持列表（getSupportedHttpMethods() 为 null），要验"列出支持的方法"必须用双参
        ProblemDetail problem = handler.handleMethodNotSupported(
                new org.springframework.web.HttpRequestMethodNotSupportedException(
                        "DELETE", java.util.List.of("GET", "POST")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("DELETE").contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415，点名收到的类型")
    void mediaTypeNotSupported() {
        ProblemDetail problem = handler.handleMediaTypeNotSupported(
                new org.springframework.web.HttpMediaTypeNotSupportedException(
                        org.springframework.http.MediaType.TEXT_PLAIN,
                        java.util.List.of(org.springframework.http.MediaType.APPLICATION_JSON)));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(problem.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(problem.getDetail()).contains("text/plain");
    }

    @Test
    @DisplayName("方法不支持但引擎给不出支持列表时，detail 写“未知”而不是 null")
    void methodNotSupportedWithoutSupportedList() {
        var ex = org.mockito.Mockito.mock(org.springframework.web.HttpRequestMethodNotSupportedException.class);
        org.mockito.Mockito.when(ex.getMethod()).thenReturn("TRACE");
        org.mockito.Mockito.when(ex.getSupportedHttpMethods()).thenReturn(null);

        ProblemDetail problem = handler.handleMethodNotSupported(ex);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getDetail()).contains("TRACE").contains("未知");
    }
}
