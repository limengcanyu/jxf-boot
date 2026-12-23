package org.asura.schedule.job;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.schedule.service.SettlementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Trigger;
import org.quartz.TriggerKey;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Job 本体：成功时把统计交给记录器，失败时不要求 Quartz 立即重跑。
 */
class SettlementJobTest {

    private SettlementService service;
    private JobExecutionRecorder recorder;
    private SettlementJob job;

    @BeforeEach
    void setUp() {
        service = new SettlementService(new InMemorySettlementRepository(), new ScheduleProperties(
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, false,
                        ScheduleProperties.DEFAULT_ZONE)));
        recorder = new JobExecutionRecorder();
        job = new SettlementJob();
        job.setSettlementService(service);
        job.setRecorder(recorder);
    }

    @Test
    @DisplayName("执行成功：processed 就是本轮条数，记录里没有 error")
    void successfulRunRecordsProcessedCount() throws JobExecutionException {
        job.execute(context());

        JobExecutionRecorder.JobExecution execution = recorder.recent("settlementJob").getFirst();
        assertThat(execution.processed()).isEqualTo(5);
        // 种子数据里 S-4/S-5 是必然失败的单：processed 是"取到几条"，不是"成了几条"
        assertThat(execution.succeeded()).isEqualTo(3);
        assertThat(execution.failed()).isEqualTo(2);
        assertThat(execution.error()).isNull();
        assertThat(execution.jobName()).isEqualTo("settlementJob");
        assertThat(recorder.maxConcurrent("settlementJob")).isEqualTo(1);
    }

    @Test
    @DisplayName("执行失败：包装成 JobExecutionException 且 refireImmediately=false，记录里带异常摘要")
    void failureIsRecordedAndNotRefired() {
        SettlementService broken = mock(SettlementService.class);
        when(broken.processBatch()).thenThrow(new IllegalStateException("db down"));
        job.setSettlementService(broken);

        assertThatThrownBy(() -> job.execute(context()))
                .isInstanceOf(JobExecutionException.class)
                .satisfies(ex -> assertThat(((JobExecutionException) ex).refireImmediately()).isFalse());

        JobExecutionRecorder.JobExecution execution = recorder.recent("settlementJob").getFirst();
        assertThat(execution.processed()).isZero();
        assertThat(execution.succeeded()).isZero();
        assertThat(execution.failed()).isZero();
        assertThat(execution.error()).contains("IllegalStateException").contains("db down");
    }

    private static JobExecutionContext context() {
        JobDetail detail = mock(JobDetail.class);
        when(detail.getKey()).thenReturn(JobKey.jobKey("settlementJob", "asura"));
        Trigger trigger = mock(Trigger.class);
        when(trigger.getKey()).thenReturn(TriggerKey.triggerKey("settlementJobTrigger", "asura"));
        JobExecutionContext context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(detail);
        when(context.getTrigger()).thenReturn(trigger);
        return context;
    }
}