package org.asura.batch.web.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.skip.SkipLimitExceededException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 执行快照的换算规则。
 *
 * <p>四条容易错的地方：所有 step 的读写跳过要**累加**（只看最后一个 step 会把前几个的计数漏掉）；
 * 失败原因要取 **job + step 两级**（只读 job 级时，跳过超限这类 step 级失败的原因一个字都没有）；
 * job 级 {@code ExecutionContext} 要吐出来（否则 promotion listener 白做，tasklet 模式响应里没有任何结果）；
 * 时间戳必须带时区（{@code LocalDateTime} 序列化后没有偏移，跨时区客户端会误读）。
 * 失败原因只取"类型 + 消息"，整个堆栈塞进响应体会把接口撑爆，也会泄漏内部路径。</p>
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
    @DisplayName("step 级失败原因也要收：跳过超限时 job 级异常列表是空的，原因记在 step 上")
    void collectsStepLevelFailures() {
        JobExecution execution = execution(11L, "importPersonJob", "run-11");
        execution.setStatus(BatchStatus.FAILED);
        execution.setExitStatus(ExitStatus.FAILED);
        StepExecution step = step(execution, "importPersonStep", 6, 0, 5);
        step.addFailureException(new SkipLimitExceededException(5, new IllegalArgumentException("age -1")));
        execution.addStepExecutions(List.of(step));

        // 框架原样的 job 级列表确实是空的——这就是修之前 failures 为 [] 的原因
        assertThat(execution.getFailureExceptions()).isEmpty();

        JobExecutionResponse response = JobExecutionResponse.from(execution);

        assertThat(response.failures()).hasSize(1);
        assertThat(response.failures().get(0)).startsWith("SkipLimitExceededException:");
    }

    @Test
    @DisplayName("job 级与 step 级都有失败时合并去重，job 级在前")
    void mergesJobAndStepFailures() {
        JobExecution execution = execution(12L, "importPersonJob", "run-12");
        execution.addFailureException(new IllegalStateException("写库失败"));
        StepExecution step = step(execution, "importPersonStep", 1, 0, 1);
        step.addFailureException(new SkipLimitExceededException(1, new IllegalArgumentException("age -1")));
        execution.addStepExecutions(List.of(step));

        assertThat(JobExecutionResponse.from(execution).failures())
                .containsExactly("IllegalStateException: 写库失败",
                        "SkipLimitExceededException: " + new SkipLimitExceededException(1, new IllegalArgumentException("age -1")).getMessage());
    }

    @Test
    @DisplayName("同一个异常对象同时挂在 job 和 step 上时只出现一次，但两条同文案的不同异常都要留")
    void failuresAreDedupedByInstanceNotByMessage() {
        JobExecution execution = execution(14L, "importPersonJob", "run-14");
        IllegalStateException shared = new IllegalStateException("写库失败");
        execution.addFailureException(shared);
        StepExecution step = step(execution, "importPersonStep", 2, 0, 2);
        step.addFailureException(shared);
        // 两行不同的脏数据，消息完全一样：按文案去重会把第二条吞掉，运维就少看到一条被丢的行
        step.addFailureException(new IllegalArgumentException("age 不是数字"));
        step.addFailureException(new IllegalArgumentException("age 不是数字"));
        execution.addStepExecutions(List.of(step));

        assertThat(JobExecutionResponse.from(execution).failures()).containsExactly(
                "IllegalStateException: 写库失败",
                "IllegalArgumentException: age 不是数字",
                "IllegalArgumentException: age 不是数字");
    }

    @Test
    @DisplayName("没有消息的异常写成「(无消息)」，不产出 X: null")
    void nullMessageIsExplicit() {
        JobExecution execution = execution(13L, "x", "r");
        execution.addFailureException(new IllegalStateException());

        assertThat(JobExecutionResponse.from(execution).failures()).containsExactly("IllegalStateException: (无消息)");
    }

    @Test
    @DisplayName("jobContext 暴露提升上来的业务键，滤掉框架写的 batch.version")
    void exposesJobContextWithoutFrameworkNoise() {
        JobExecution execution = execution(14L, "numberPipelineJob", "run-14");
        execution.getExecutionContext().putLong("total", 110L);
        execution.getExecutionContext().putInt("numberCount", 10);
        execution.getExecutionContext().putString("batch.version", "6.1.0");

        Map<String, Object> context = JobExecutionResponse.from(execution).jobContext();

        assertThat(context).containsEntry("total", 110L).containsEntry("numberCount", 10);
        assertThat(context).doesNotContainKey("batch.version");
    }

    @Test
    @DisplayName("时间戳带时区偏移：客户端不会把 UTC 当成自己的本地时间")
    void timestampsCarryOffset() {
        JobExecution execution = execution(15L, "x", "r");
        LocalDateTime start = LocalDateTime.of(2026, 12, 14, 10, 0);
        execution.setStartTime(start);

        OffsetDateTime actual = JobExecutionResponse.from(execution).startTime();

        assertThat(actual).isEqualTo(start.atZone(ZoneId.systemDefault()).toOffsetDateTime());
        assertThat(actual.getOffset()).isEqualTo(ZoneId.systemDefault().getRules().getOffset(start));
    }

    @Test
    @DisplayName("没有 runId 参数时返回 null，而不是抛 NPE")
    void missingRunIdIsNull() {
        JobExecution execution = new JobExecution(9L, new JobInstance(1L, "cleanupJob"),
                new JobParametersBuilder().toJobParameters());

        assertThat(JobExecutionResponse.from(execution).runId()).isNull();
        assertThat(JobExecutionResponse.from(execution).jobName()).isEqualTo("cleanupJob");
    }

    @Test
    @DisplayName("失败原因集合为 null、元素为 null、同一实例重复：都不该让快照接口 500")
    void toleratesNullFailureCollectionsAndNullElements() {
        List<String> failures = new java.util.ArrayList<>();
        java.util.Set<Throwable> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        // 自定义 JobExecution 实现可能返回 null 而不是空集合
        JobExecutionResponse.collect(failures, seen, null);
        assertThat(failures).isEmpty();

        IllegalStateException boom = new IllegalStateException("写库失败");
        JobExecutionResponse.collect(failures, seen, java.util.Arrays.asList(boom, null, boom));

        // 同一实例只留一条，null 元素跳过而不是变 "NullPointerException: ..."
        assertThat(failures).containsExactly("IllegalStateException: 写库失败");
    }

    @Test
    @DisplayName("消息只有空白时也写「(无消息)」，不产出 X:    ")
    void blankMessageIsTreatedAsMissing() {
        JobExecution execution = execution(17L, "x", "r");
        execution.addFailureException(new IllegalStateException("   "));

        assertThat(JobExecutionResponse.from(execution).failures()).containsExactly("IllegalStateException: (无消息)");
    }

    @Test
    @DisplayName("jobContext 的键为 null 时跳过：拼 batch. 前缀判断会 NPE")
    void nullContextKeyIsInvisible() {
        assertThat(JobExecutionResponse.isVisibleContextKey(null)).isFalse();
        assertThat(JobExecutionResponse.isVisibleContextKey("batch.version")).isFalse();
        assertThat(JobExecutionResponse.isVisibleContextKey("total")).isTrue();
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
