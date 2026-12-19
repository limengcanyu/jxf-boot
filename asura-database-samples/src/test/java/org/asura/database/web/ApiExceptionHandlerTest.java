package org.asura.database.web;

import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到 ProblemDetail 的映射：业务异常保留文案，未预期异常不外泄细节。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void apiExceptionKeepsStatusAndDetail() {
        ProblemDetail problem = handler.handleApiException(new ResourceNotFoundException("用户不存在：7"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getDetail()).isEqualTo("用户不存在：7");
        assertThat(problem.getTitle()).isEqualTo("Not Found");
    }

    @Test
    void conflictIsAlsoAnApiException() {
        ProblemDetail problem = handler.handleApiException(new ConflictException("邮箱已存在"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("Conflict");
    }

    @Test
    void integrityViolationBecomes409WithoutLeakingSql() {
        ProblemDetail problem = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException("insert failed", new IllegalStateException("UK_SYS_USER_EMAIL")));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getDetail()).isEqualTo("数据冲突，请检查唯一字段");
    }

    @Test
    void illegalArgumentBecomes400() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("年龄不合法"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("年龄不合法");
    }

    @Test
    void unexpectedExceptionIsMaskedAs500() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("连接池耗尽"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
    }
}
