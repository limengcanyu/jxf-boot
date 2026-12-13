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
}