package org.asura.schedule.web.dto;

import org.asura.schedule.service.SettlementJobAdmin;
import org.asura.schedule.service.JobExecutionRecorder;

import java.time.Instant;
import java.util.List;

/**
 * 任务状态视图。字段选的是运维真正会看的：下次什么时候跑、上次跑了多久、上次有没有报错。
 */
public record JobStatusView(String jobName,
                            String cron,
                            String triggerState,
                            Instant nextFireTime,
                            Instant previousFireTime,
                            int recentExecutions,
                            LastExecutionView lastExecution,
                            List<ExecutionView> executions) {

    public static JobStatusView from(SettlementJobAdmin.JobStatus status) {
        List<ExecutionView> executions = status.recentExecutions().stream()
                .map(ExecutionView::from)
                .toList();
        LastExecutionView last = status.recentExecutions().isEmpty()
                ? null
                : LastExecutionView.from(status.recentExecutions().getFirst());
        return new JobStatusView(status.jobName(), status.cron(), status.triggerState(),
                status.nextFireTime(), status.previousFireTime(),
                status.recentExecutions().size(), last, executions);
    }

    public record LastExecutionView(Instant startedAt, long costMillis, int processed,
                                    int succeeded, int failed, String error, String workerThread) {

        public static LastExecutionView from(JobExecutionRecorder.JobExecution execution) {
            return new LastExecutionView(execution.startedAt(), execution.costMillis(),
                    execution.processed(), execution.succeeded(), execution.failed(),
                    execution.error(), execution.workerThread());
        }
    }

    public record ExecutionView(Instant startedAt, long costMillis, int processed,
                                int succeeded, int failed, String error, String workerThread) {

        public static ExecutionView from(JobExecutionRecorder.JobExecution execution) {
            return new ExecutionView(execution.startedAt(), execution.costMillis(),
                    execution.processed(), execution.succeeded(), execution.failed(),
                    execution.error(), execution.workerThread());
        }
    }
}