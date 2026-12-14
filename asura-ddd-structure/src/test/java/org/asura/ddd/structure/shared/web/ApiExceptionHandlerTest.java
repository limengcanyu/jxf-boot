package org.asura.ddd.structure.shared.web;

import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;
import org.asura.ddd.structure.user.domain.exception.UserNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到 HTTP 状态码的映射。
 * <p>
 * 配置表里写错一个状态码，前端就得跟着改一遍拦截逻辑，所以这里逐个钉死。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void notFoundMapsTo404() {
        ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("订单不存在：o1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("订单不存在：o1");
    }

    @Test
    void conflictMapsTo409() {
        ProblemDetail problem = handler.handleConflict(new ConflictException("库存不足"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("当前状态不允许该操作");
    }

    @Test
    void badRequestMapsTo400() {
        ProblemDetail problem = handler.handleBadRequest(new BadRequestException("数量必须为正数：0"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("数量必须为正数：0");
    }

    @Test
    void otherDomainExceptionsMapTo422() {
        ProblemDetail problem = handler.handleDomain(new UserNotFoundException("u1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT.value());
        assertThat(problem.getTitle()).isEqualTo("业务规则拒绝");
    }

    @Test
    void validationErrorsAreListedFieldByField() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "username", "用户名不能为空"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(ex, new HttpHeaders(),
                HttpStatus.BAD_REQUEST, request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getProperties()).containsEntry("errors", java.util.List.of("username: 用户名不能为空"));
    }

    @Test
    void unreadableBodyMapsTo400() {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("bad json", emptyBody());

        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(ex, new HttpHeaders(),
                HttpStatus.BAD_REQUEST, request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
    }

    private static ServletWebRequest request() {
        return new ServletWebRequest(new MockHttpServletRequest());
    }

    private static HttpInputMessage emptyBody() {
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(new byte[0]);
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        };
    }
}