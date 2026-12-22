package org.asura.batch.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.asura.batch.exception.ExecutionNotFoundException;
import org.asura.batch.exception.JobLaunchConflictException;
import org.asura.batch.exception.JobNotFoundException;
import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.repository.explore.JobExplorer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动与查询的语义翻译。
 *
 * <p>这个类存在的意义是把 Spring Batch 的受检异常翻成 HTTP：同参数重复启动/仍在跑/需要重启 → 409，
 * job 名不存在 → 404，执行记录不存在 → 404。翻译漏一种，调用方就会收到 500——
 * 明明是"你调用得不对"，却看起来像服务端炸了。</p>
 */
class JobServiceTest {

    private final JobLauncher jobLauncher = mock(JobLauncher.class);
    private final JobExplorer jobExplorer = mock(JobExplorer.class);
    private final Job importJob = mock(Job.class);
    private final Job cleanupJob = mock(Job.class);

    private final Map<String, Job> jobs = new LinkedHashMap<>();

    private JobService newService() {
        jobs.put("importPersonJob", importJob);
        jobs.put("cleanupJob", cleanupJob);
        return new JobService(jobLauncher, jobExplorer, jobs);
    }

    @Test
    @DisplayName("列表按名字排序，与注册顺序无关")
    void listJobsIsSorted() {
        List<String> names = newService().listJobs().stream().map(r -> r.name()).toList();

        assertThat(names).containsExactly("cleanupJob", "importPersonJob");
    }

    @Test
    @DisplayName("未知 job：404，不碰 launcher")
    void launchUnknownJob() throws Exception {
        JobService service = newService();

        assertThatThrownBy(() -> service.launch("nope", new LaunchCommand("r-1")))
                .isInstanceOf(JobNotFoundException.class);
        verify(jobLauncher, never()).run(any(), any());
    }

    @Test
    @DisplayName("启动成功：runId 作为参数传下去，返回执行快照")
    void launchPassesRunIdAsParameter() throws Exception {
        JobExecution execution = execution(3L, "importPersonJob", "r-1");
        when(jobLauncher.run(eq(importJob), any(JobParameters.class))).thenReturn(execution);

        JobExecutionResponse response = newService().launch("importPersonJob", new LaunchCommand("r-1"));

        ArgumentCaptor<JobParameters> captor = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobLauncher).run(eq(importJob), captor.capture());
        assertThat(captor.getValue().getString("runId")).isEqualTo("r-1");
        assertThat(response.executionId()).isEqualTo(3L);
        assertThat(response.jobName()).isEqualTo("importPersonJob");
    }

    @Test
    @DisplayName("四种\"当前状态不允许\"的异常都翻成 409，且 reason 是可照做的中文")
    void launchFailuresBecomeConflict() throws Exception {
        Map<Class<?>, String> expected = Map.of(
                JobInstanceAlreadyCompleteException.class, "同参数（runId=r-1）的运行已完成，如需重跑请换一个 runId",
                JobExecutionAlreadyRunningException.class, "同参数（runId=r-1）的运行仍在进行中",
                JobRestartException.class, "上次运行以不可重启的状态结束",
                InvalidJobParametersException.class, "参数不合规");

        for (Exception failure : List.of(
                new JobInstanceAlreadyCompleteException("A job instance already exists and is complete"),
                new JobExecutionAlreadyRunningException("A job execution for this job is already running"),
                new JobRestartException("Cannot restart"),
                new InvalidJobParametersException("Invalid parameters"))) {

            Map<String, Job> single = new LinkedHashMap<>();
            single.put("importPersonJob", importJob);
            JobLauncher launcher = mock(JobLauncher.class);
            when(launcher.run(any(), any())).thenThrow(failure);
            JobService service = new JobService(launcher, jobExplorer, single);

            assertThatThrownBy(() -> service.launch("importPersonJob", new LaunchCommand("r-1")))
                    .as(failure.getClass().getSimpleName())
                    .isInstanceOf(JobLaunchConflictException.class)
                    .hasMessageContaining("importPersonJob")
                    .hasMessageContaining(expected.get(failure.getClass()))
                    // 框架原话和 Batch 内部参数对象的 toString 都不该漏给客户端
                    .hasMessageNotContaining("identifying parameters")
                    .hasMessageNotContaining("JobParameter{");
        }
    }

    @Test
    @DisplayName("查执行历史：未知 job 404；多个实例的执行按 id 倒序合并")
    void executionsAreFlattenedAndSortedDesc() {
        JobInstance first = new JobInstance(1L, "importPersonJob");
        JobInstance second = new JobInstance(2L, "importPersonJob");
        when(jobExplorer.getJobInstances("importPersonJob", 0, 20)).thenReturn(List.of(first, second));
        when(jobExplorer.getJobExecutions(first)).thenReturn(List.of(execution(1L, "importPersonJob", "a")));
        when(jobExplorer.getJobExecutions(second)).thenReturn(List.of(execution(3L, "importPersonJob", "b")));

        JobService service = newService();

        assertThat(service.executions("importPersonJob"))
                .extracting(JobExecutionResponse::executionId)
                .containsExactly(3L, 1L);
        assertThatThrownBy(() -> service.executions("nope")).isInstanceOf(JobNotFoundException.class);
    }

    @Test
    @DisplayName("查单条执行：null 就是 404")
    void executionNotFound() {
        when(jobExplorer.getJobExecution(99L)).thenReturn(null);
        when(jobExplorer.getJobExecution(5L)).thenReturn(execution(5L, "cleanupJob", "c"));

        JobService service = newService();

        assertThatThrownBy(() -> service.execution(99L)).isInstanceOf(ExecutionNotFoundException.class);
        assertThat(service.execution(5L).executionId()).isEqualTo(5L);
    }

    private static JobExecution execution(long id, String jobName, String runId) {
        JobExecution execution = new JobExecution(id, new JobInstance(1L, jobName),
                new JobParametersBuilder().addString("runId", runId).toJobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(ExitStatus.COMPLETED);
        return execution;
    }
}
