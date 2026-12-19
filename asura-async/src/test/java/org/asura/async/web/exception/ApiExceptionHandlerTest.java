package org.asura.async.web.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 线程池满必须翻译成 503。
 *
 * <p>不翻译的话 Spring 会把它当成普通运行时异常 → 500，调用方会去查"服务是不是崩了"，
 * 而实际上只是"现在忙"。这个区别决定了上游重试策略完全不一样。
 */
class ApiExceptionHandlerTest {

    @Test
    @DisplayName("TaskRejectedException 映射为 503，并给出可读 detail")
    void taskRejectedBecomes503() {
        ProblemDetail problem = new ApiExceptionHandler()
                .handleTaskRejected(new TaskRejectedException("池满"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("异步任务被拒绝");
        assertThat(problem.getDetail()).contains("稍后重试");
    }
}
