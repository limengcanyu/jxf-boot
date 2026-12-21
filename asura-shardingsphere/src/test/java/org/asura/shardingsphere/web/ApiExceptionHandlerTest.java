package org.asura.shardingsphere.web;

import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误出口的逐条分支。
 *
 * <p>{@code WebApiTest} 走的是真实 MVC 流程，只覆盖"最常见的那一条"；这里直接调 handler，
 * 把框架版本差异、空 message、cause 链这类分支钉住。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void businessExceptionsKeepTheirOwnStatusAndTitle() {
        ProblemDetail problem = handler.handleApiException(new ResourceNotFoundException("订单不存在：9"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("Not Found");
        assertThat(problem.getDetail()).isEqualTo("订单不存在：9");
    }

    @Test
    void illegalArgumentKeepsItsOwnMessage() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("页码与每页条数都必须为正"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("页码与每页条数都必须为正");
    }

    @Test
    void typeMismatchNamesTheParameter() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", null, "userId", methodParameter(), null);

        ProblemDetail problem = handler.handleTypeMismatch(e);

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("参数类型不正确");
        assertThat(problem.getDetail()).isEqualTo("userId 参数格式不对");
    }

    @Test
    void unknownPathIs404AndAlwaysStartsWithASlash() {
        ProblemDetail absolute = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ProblemDetail relative = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));

        assertThat(absolute.getStatus()).isEqualTo(404);
        assertThat(absolute.getDetail()).isEqualTo("/api/nope");
        assertThat(relative.getDetail()).isEqualTo("/api/nope");
    }

    @Test
    void unreadableBodyDropsTheJacksonSourcePosition() {
        ProblemDetail problem = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error: Unexpected character",
                new IllegalArgumentException("bad token at [Source: (String)\"{\\\"a\\\":}\"; line: 1]"),
                null));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("bad token");
    }

    @Test
    void unreadableBodyWithoutAnyMessageFallsBackToAGenericHint() {
        ProblemDetail problem = handler.handleUnreadableBody(new HttpMessageNotReadableException("", null));

        assertThat(problem.getDetail()).isEqualTo("请求体无法解析");
    }

    @Test
    void blankOrMissingCauseMessageDoesNotEraseTheOuterOne() {
        ProblemDetail blank = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException("   "), null));
        ProblemDetail absent = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException((String) null), null));

        assertThat(blank.getDetail()).isEqualTo("请求体为空");
        assertThat(absent.getDetail()).isEqualTo("请求体为空");
    }

    @Test
    void messageWithoutSourcePositionIsKeptAsIs() {
        ProblemDetail problem = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("Required request body is missing", null));

        assertThat(problem.getDetail()).isEqualTo("Required request body is missing");
    }

    @Test
    void unexpectedErrorResponseKeepsItsOwnStatus() {
        ResponseEntity<Object> response = handler.handleUnexpected(
                new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void unexpectedFailureIsHiddenAs500() {
        ResponseEntity<Object> response = handler.handleUnexpected(new IllegalStateException("数据库挂了"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(((ProblemDetail) response.getBody()).getDetail()).isEqualTo("服务内部错误");
    }

    private static MethodParameter methodParameter() {
        try {
            return new MethodParameter(OrderController.class.getDeclaredMethod("listByUser", Long.class), 0);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
}
