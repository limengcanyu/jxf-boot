package org.asura.batch.web.dto;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.step.StepExecution;

/**
 * 一次 job 执行的快照。
 *
 * <p>读写跳过三个计数是**所有 step 累加**的结果：chunk 模式下 read/write 按 item 计，
 * 与"处理了多少条业务数据"对齐；失败原因只取 {@code Throwable} 的类型和消息，
 * 不把整个堆栈塞进响应体。
 */
public record JobExecutionResponse(
        long executionId,
        String jobName,
        String runId,
        String status,
        String exitCode,
        LocalDateTime startTime,
        LocalDateTime endTime,
        long readCount,
        long writeCount,
        long skipCount,
        List<String> failures) {

    public static JobExecutionResponse from(JobExecution execution) {
        long read = 0;
        long write = 0;
        long skip = 0;
        for (StepExecution stepExecution : execution.getStepExecutions()) {
            read += stepExecution.getReadCount();
            write += stepExecution.getWriteCount();
            skip += stepExecution.getSkipCount();
        }

        List<String> failures = execution.getFailureExceptions().stream()
                .map(throwable -> throwable.getClass().getSimpleName() + ": " + throwable.getMessage())
                .toList();

        return new JobExecutionResponse(
                execution.getId(),
                execution.getJobInstance().getJobName(),
                execution.getJobParameters().getString("runId"),
                execution.getStatus().name(),
                execution.getExitStatus().getExitCode(),
                execution.getStartTime(),
                execution.getEndTime(),
                read,
                write,
                skip,
                failures);
    }
}
