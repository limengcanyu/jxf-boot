package org.asura.mybatisplus.sharding.jdbc.web;

import org.asura.mybatisplus.sharding.jdbc.exception.ResourceNotFoundException;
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
 * 错误出口的逐条分支：MVC 集成测试只覆盖"最常见的那一条"，这里把剩下的兜底也钉住。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void businessExceptionsKeepTheirOwnStatusAndTitle() {
        ProblemDetail problem = handler.handleApiException(ResourceNotFoundException.of("订单", 9L));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("Not Found");
        assertThat(problem.getDetail()).isEqualTo("订单 不存在：9");
    }

    @Test
    void typeMismatchWithoutResolvableTypeStillAnswers400() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", null, "userId", methodParameter(), null);

        ProblemDetail problem = handler.handleTypeMismatch(e);

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).contains("userId").contains("未知类型");
    }

    @Test
    void unknownPathIs404WithTheRequestedPath() {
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
                new IllegalArgumentException("bad token at [Source: (String)\"{\\\"a\\\":}\"; line: 1, column: 7]"),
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
    void blankCauseMessageDoesNotEraseTheOuterOne() {
        ProblemDetail problem = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException("   "), null));

        assertThat(problem.getDetail()).isEqualTo("请求体为空");
    }

    @Test
    void causeWithoutMessageIsSkipped() {
        ProblemDetail problem = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException((String) null), null));

        assertThat(problem.getDetail()).isEqualTo("请求体为空");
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
            return new MethodParameter(OrderController.class.getDeclaredMethod("list", Long.class), 0);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
}
