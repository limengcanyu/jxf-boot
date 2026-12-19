package org.asura.schedule.web.exception;

import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常翻译：业务异常 → 404/409 ProblemDetail，标题与 detail 都要能直接给前端看。
 */
class ApiExceptionHandlerTest {

    @Test
    @DisplayName("JobNotRegisteredException 翻成 404")
    void translatesMissingJob() {
        ProblemDetail problem = new ApiExceptionHandler().handleJobNotRegistered(new JobNotRegisteredException("ghost"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("任务不存在");
        assertThat(problem.getDetail()).isEqualTo("任务未注册：ghost");
    }

    @Test
    @DisplayName("JobNotScheduledException 翻成 409：任务在、只是没上闹钟，不能报 404")
    void translatesUnscheduledJob() {
        ProblemDetail problem = new ApiExceptionHandler()
                .handleJobNotScheduled(new JobNotScheduledException("settlementJob"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("任务未挂 cron 触发器");
        assertThat(problem.getDetail()).isEqualTo("任务未挂 cron 触发器：settlementJob");
    }
}