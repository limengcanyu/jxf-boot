package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.exception.BadRequestException;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.web.dto.CreateUserRequest;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应契约（RFC 9457）。
 * <p>
 * 这里最值得守的是"没有 Exception 兜底"：多一个 {@code @ExceptionHandler(Exception.class)}
 * 就会把 405/415 变成 500，并把内部异常原文回给调用方。所以下面专门断言
 * 父类处理链上的 400/405 仍然按原状态码输出。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void notFoundMapsTo404WithMessageAsDetail() {
        ProblemDetail problem = handler.handleNotFound(new UserNotFoundException(42L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).contains("42");
    }

    @Test
    void conflictMapsTo409() {
        ProblemDetail problem = handler.handleConflict(new ConflictException("用户已处于禁用状态"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("当前状态不允许该操作");
        assertThat(problem.getDetail()).isEqualTo("用户已处于禁用状态");
    }

    @Test
    void badRequestMapsTo400() {
        ProblemDetail problem = handler.handleBadRequest(new BadRequestException("年龄应在 1~150 之间"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求不合法");
    }

    @Test
    void validationErrorsAreFlattenedIntoErrorsArray() throws Exception {
        Method method = String.class.getDeclaredMethod("length");
        MethodParameter parameter = new MethodParameter(method, -1);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new CreateUserRequest("m", 0, "bad"), "request");
        binding.rejectValue("username", "Pattern", "用户名需为 3~32 位字母、数字或下划线");

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                new MethodArgumentNotValidException(parameter, binding),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("参数校验失败");
        assertThat(body.getProperties()).containsKey("errors");
        assertThat(body.getProperties().get("errors").toString()).contains("username: 用户名需为");
    }

    @Test
    void unreadableBodyKeepsOriginalStatus() {
        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad json", null, null) {
                },
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("请求体格式错误");
    }

    private static ServletWebRequest webRequest() {
        return new ServletWebRequest(new org.springframework.mock.web.MockHttpServletRequest());
    }
}