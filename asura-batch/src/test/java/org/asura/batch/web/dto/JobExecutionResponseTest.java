package org.asura.batch.web.dto;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行快照的换算规则。
 *
 * <p>两条容易错的地方：所有 step 的读写跳过要**累加**（只看最后一个 step 会把前几个的计数漏掉），
 * 失败原因只取"类型 + 消息"（整个堆栈塞进响应体会把接口撑爆，也会泄漏内部路径）。</p>
 */
class JobExecutionResponseTest {

    @Test
    @DisplayName("多个 step 的读/写/跳过累加，状态与退出码照抄")
    void sumsCountersAcrossSteps() {
        JobExecution execution = execution(7L, "importPersonJob", "run-7");
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(new ExitStatus("COMPLETED", "ok"));
        execution.setStartTime(LocalDateTime.of(2026, 12, 14, 10, 0));
        execution.setEndTime(LocalDateTime.of(2026, 12, 14, 10, 1));

        StepExecution first = step(execution, "readWriteStep", 5, 5, 0);
        StepExecution second = step(execution, "cleanupStep", 2, 1, 3);
        // 必须显式挂到执行上：StepExecution 的构造器只记 jobExecutionId，不会把自己塞进列表
        execution.addStepExecutions(List.of(first, second));

        JobExecutionResponse response = JobExecutionResponse.from(execution);

        assertThat(response.executionId()).isEqualTo(7L);
        assertThat(response.jobName()).isEqualTo("importPersonJob");
        assertThat(response.runId()).isEqualTo("run-7");
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.exitCode()).isEqualTo("COMPLETED");
        assertThat(response.readCount()).isEqualTo(7);
        assertThat(response.writeCount()).isEqualTo(6);
        assertThat(response.skipCount()).isEqualTo(3);
        assertThat(response.failures()).isEmpty();
        assertThat(response.startTime()).isNotNull();
        assertThat(response.endTime()).isNotNull();
        // 两个 step 都挂到执行上，上面的累加才是真的（不是构造参数凑出来的）
        assertThat(execution.getStepExecutions()).containsExactly(first, second);
    }

    @Test
    @DisplayName("失败原因取类型+消息，不含堆栈")
    void failuresAreFlattened() {
        JobExecution execution = execution(8L, "importPersonJob", "run-8");
        execution.setStatus(BatchStatus.FAILED);
        execution.setExitStatus(ExitStatus.FAILED);
        execution.addFailureException(new IllegalStateException("写库失败"));

        JobExecutionResponse response = JobExecutionResponse.from(execution);

        assertThat(response.failures()).containsExactly("IllegalStateException: 写库失败");
        assertThat(response.readCount()).isZero();
    }

    @Test
    @DisplayName("没有 runId 参数时返回 null，而不是抛 NPE")
    void missingRunIdIsNull() {
        JobExecution execution = new JobExecution(9L, new JobInstance(1L, "cleanupJob"),
                new JobParametersBuilder().toJobParameters());

        assertThat(JobExecutionResponse.from(execution).runId()).isNull();
        assertThat(JobExecutionResponse.from(execution).jobName()).isEqualTo("cleanupJob");
    }

    private static JobExecution execution(long id, String jobName, String runId) {
        return new JobExecution(id, new JobInstance(1L, jobName),
                new JobParametersBuilder().addString("runId", runId).toJobParameters());
    }

    private static StepExecution step(JobExecution execution, String name, long read, long write, long skip) {
        StepExecution step = new StepExecution(name, execution);
        step.setReadCount(read);
        step.setWriteCount(write);
        step.setReadSkipCount(skip);
        return step;
    }

    @Test
    @DisplayName("PersonResponse 只搬三个字段")
    void personResponseCopiesFields() {
        PersonResponse response = PersonResponse.from(new org.asura.batch.domain.Person("JILL", "DOE", 24));

        assertThat(response).isEqualTo(new PersonResponse("JILL", "DOE", 24));
    }

    @Test
    @DisplayName("JobInfoResponse 就是名字")
    void jobInfoResponseWrapsName() {
        assertThat(new JobInfoResponse("cleanupJob").name()).isEqualTo("cleanupJob");
    }

    @Test
    @DisplayName("列表为空而不是 null")
    void emptyFailuresAreEmptyList() {
        JobExecution execution = execution(10L, "x", "r");

        assertThat(JobExecutionResponse.from(execution).failures()).isEqualTo(List.of());
    }
}
