package org.asura.mongodb.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * 统一异常出口：每条业务错误都要落到"能被调用方正确理解"的状态码上。
 *
 * <p>这个类守的是一条硬约定：<b>400 表示你传错了、404 表示引用的东西不存在、
 * 409 表示当前状态不允许、500 才表示服务端真的出问题</b>。整改前 7 条业务错误全落在 500。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("商品不存在：404，detail 保留是哪个 id")
    void notFound() {
        ProblemDetail problem = handler.handleNotFound(new ProductNotFoundException("p-1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
        assertThat(problem.getDetail()).isEqualTo("商品不存在: p-1");
    }

    @Test
    @DisplayName("库存不足：409，detail 带可用与需要数量")
    void insufficientStock() {
        ProblemDetail problem = handler.handleInsufficientStock(new InsufficientStockException("p-1", 2, 5));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("库存不足");
        assertThat(problem.getDetail()).contains("可用 2").contains("需要 5");
    }

    @Test
    @DisplayName("乐观锁冲突：409 并提示可重试（不是 500 让人去联系运维）")
    void optimisticLock() {
        ProblemDetail problem = handler.handleOptimisticLock(
                new OptimisticLockingFailureException("Version mismatch"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("并发更新冲突");
        assertThat(problem.getDetail()).contains("重试");
    }

    @Test
    @DisplayName("库存相加溢出：409，不把库存写成负数")
    void overflow() {
        ProblemDetail problem = handler.handleOverflow(new ArithmeticException("integer overflow"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("库存溢出");
    }

    @Test
    @DisplayName("参数不合法：400，detail 用业务原话")
    void illegalArgument() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("价格必须大于 0"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("价格必须大于 0");
    }

    @Test
    @DisplayName("兜底：带 ErrorResponse 的异常保留自己的状态码，别把 Spring 的 404 改成 500")
    void unexpectedKeepsOwnStatus() {
        ProblemDetail problem = handler.handleUnexpected(
                new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "no route"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("兜底：未知异常 500，且不把异常消息漏给客户端")
    void unexpected() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("Mongo 连接断了"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).isEqualTo("请稍后重试").doesNotContain("Mongo");
    }
}