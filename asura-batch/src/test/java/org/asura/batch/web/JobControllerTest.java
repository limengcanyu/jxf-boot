package org.asura.batch.web;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.asura.batch.service.JobService;
import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.asura.batch.web.dto.JobInfoResponse;
import org.asura.batch.web.dto.LaunchJobRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 控制器这一层只做一件事：把"可选 runId"补成"必有 runId"。
 *
 * <p>这里的四个分支（无请求体、无 runId、runId 全空白、正常 runId）决定 job 会不会被误判成
 * "同一次运行"：漏掉任何一个，要么重复触发被 409 挡住，要么两次不同的触发被合并成一次。
 */
class JobControllerTest {

    private final JobService jobService = mock(JobService.class);

    private final JobController controller = new JobController(jobService);

    private final JobExecutionResponse response = new JobExecutionResponse(
            1L, "importPersonJob", "run", "COMPLETED", "COMPLETED",
            OffsetDateTime.now(), OffsetDateTime.now(), 0, 0, 0, List.of(), Map.of());

    @Test
    @DisplayName("没有请求体 → 服务端生成 runId")
    void missingBodyGeneratesRunId() {
        when(jobService.launch(eq("importPersonJob"), any(LaunchCommand.class))).thenReturn(response);

        controller.launch("importPersonJob", null);

        assertThat(capturedRunId()).isNotBlank();
    }

    @Test
    @DisplayName("launch 把服务层的结果原样返回（返回 null 等于触发成功却查不到执行号）")
    void launchReturnsServiceResult() {
        when(jobService.launch(eq("importPersonJob"), any(LaunchCommand.class))).thenReturn(response);

        assertThat(controller.launch("importPersonJob", null)).isSameAs(response);
    }

    @Test
    @DisplayName("请求体里 runId 为 null → 服务端生成")
    void nullRunIdGeneratesRunId() {
        when(jobService.launch(eq("importPersonJob"), any(LaunchCommand.class))).thenReturn(response);

        controller.launch("importPersonJob", new LaunchJobRequest(null));

        assertThat(capturedRunId()).isNotBlank();
    }

    @Test
    @DisplayName("runId 全是空白 → 也生成，不能把空白当成本次运行标识")
    void blankRunIdGeneratesRunId() {
        when(jobService.launch(eq("importPersonJob"), any(LaunchCommand.class))).thenReturn(response);

        controller.launch("importPersonJob", new LaunchJobRequest("   "));

        assertThat(capturedRunId()).isNotBlank();
    }

    @Test
    @DisplayName("给了 runId → 原样透传给服务层（幂等抓手）")
    void providedRunIdIsPassedThrough() {
        when(jobService.launch(eq("importPersonJob"), any(LaunchCommand.class))).thenReturn(response);

        controller.launch("importPersonJob", new LaunchJobRequest("nightly-20261217"));

        assertThat(capturedRunId()).isEqualTo("nightly-20261217");
    }

    @Test
    @DisplayName("三个查询接口都是纯透传：返回 null 就等于前端永远看不到数据")
    void queryEndpointsPassServiceResultsThrough() {
        JobExecutionResponse another = new JobExecutionResponse(
                2L, "numberPipelineJob", "run-2", "COMPLETED", "COMPLETED",
                OffsetDateTime.now(), OffsetDateTime.now(), 3, 3, 0, List.of(), Map.of());
        JobInfoResponse importJob = new JobInfoResponse("importPersonJob");
        JobInfoResponse pipelineJob = new JobInfoResponse("numberPipelineJob");
        when(jobService.listJobs()).thenReturn(List.of(importJob, pipelineJob));
        when(jobService.executions("importPersonJob")).thenReturn(List.of(another));
        when(jobService.execution(2L)).thenReturn(another);

        assertThat(controller.list()).containsExactly(importJob, pipelineJob);
        assertThat(controller.executions("importPersonJob")).containsExactly(another);
        assertThat(controller.execution(2L)).isSameAs(another);
    }

    private String capturedRunId() {
        ArgumentCaptor<LaunchCommand> captor = ArgumentCaptor.forClass(LaunchCommand.class);
        verify(jobService).launch(eq("importPersonJob"), captor.capture());
        return captor.getValue().runId();
    }
}