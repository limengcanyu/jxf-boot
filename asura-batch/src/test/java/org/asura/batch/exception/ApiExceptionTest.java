package org.asura.batch.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三个业务异常的状态码与文案。
 *
 * <p>这些类是 HTTP 语义的唯一来源：{@code ApiExceptionHandler} 直接拿 {@code getStatus()} 当响应码、
 * 拿 {@code getMessage()} 当 detail。状态码写错不会编译失败，只会让"job 不存在"变成 500。</p>
 */
class ApiExceptionTest {

    @Test
    @DisplayName("job 名不存在是 404，文案带上名字")
    void jobNotFound() {
        JobNotFoundException exception = new JobNotFoundException("nope");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).isEqualTo("job 不存在：nope");
    }

    @Test
    @DisplayName("执行记录不存在是 404，文案带上 id")
    void executionNotFound() {
        ExecutionNotFoundException exception = new ExecutionNotFoundException(99L);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).isEqualTo("执行记录不存在：99");
    }

    @Test
    @DisplayName("同参数重复启动是 409，而不是 400/500")
    void launchConflict() {
        JobLaunchConflictException exception = new JobLaunchConflictException("importPersonJob", "已完成");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getMessage()).isEqualTo("job 无法启动：importPersonJob，已完成");
    }
}
