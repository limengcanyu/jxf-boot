package org.asura.schedule.web.dto;

import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.schedule.service.SettlementJobAdmin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 视图转换：空历史不能 NPE，lastExecution 只在有执行时出现。
 */
class ScheduleViewsTest {

    @Test
    @DisplayName("有执行历史：recentExecutions 计数、lastExecution 取第一条")
    void jobStatusWithHistory() {
        JobExecutionRecorder.JobExecution first = execution(Instant.parse("2026-01-02T00:00:00Z"), 5, null);
        JobExecutionRecorder.JobExecution second = execution(Instant.parse("2026-01-01T00:00:00Z"), 3, "boom");
        SettlementJobAdmin.JobStatus status = new SettlementJobAdmin.JobStatus(
                "settlementJob", "0/2 * * * * ?", "NORMAL", null, null, List.of(first, second));

        JobStatusView view = JobStatusView.from(status);

        assertThat(view.recentExecutions()).isEqualTo(2);
        assertThat(view.executions()).hasSize(2);
        assertThat(view.lastExecution()).isNotNull();
        assertThat(view.lastExecution().processed()).isEqualTo(5);
        assertThat(view.executions().get(1).error()).isEqualTo("boom");
    }

    @Test
    @DisplayName("无执行历史：lastExecution 为 null，不做 getFirst 越界")
    void jobStatusWithoutHistory() {
        SettlementJobAdmin.JobStatus status = new SettlementJobAdmin.JobStatus(
                "settlementJob", "0/2 * * * * ?", "PAUSED", Instant.EPOCH, null, List.of());

        JobStatusView view = JobStatusView.from(status);

        assertThat(view.recentExecutions()).isZero();
        assertThat(view.lastExecution()).isNull();
        assertThat(view.executions()).isEmpty();
    }

    @Test
    @DisplayName("结算单视图保留状态名与错误摘要")
    void settlementView() {
        SettlementRecord record = new SettlementRecord("S-1", "ORD-1001ERR", new BigDecimal("9.90"),
                SettlementStatus.DEAD, 3, "对账不平", Instant.EPOCH);

        SettlementView view = SettlementView.from(record);

        assertThat(view.id()).isEqualTo("S-1");
        assertThat(view.status()).isEqualTo("DEAD");
        assertThat(view.attempts()).isEqualTo(3);
        assertThat(view.lastError()).isEqualTo("对账不平");
        assertThat(view.amount()).isEqualByComparingTo("9.90");
    }

    @Test
    @DisplayName("汇总视图就是 counts + total 的薄壳")
    void summaryView() {
        SettlementSummaryView view = new SettlementSummaryView(Map.of(SettlementStatus.PENDING, 2L), 2);

        assertThat(view.total()).isEqualTo(2);
        assertThat(view.counts()).containsEntry(SettlementStatus.PENDING, 2L);
    }

    @Test
    @DisplayName("触发受理视图带任务名与时间")
    void triggeredView() {
        TriggeredView view = new TriggeredView("settlementJob", Instant.EPOCH);

        assertThat(view.jobName()).isEqualTo("settlementJob");
        assertThat(view.triggeredAt()).isEqualTo(Instant.EPOCH);
    }

    @Test
    @DisplayName("执行记录把 succeeded/failed 一并透给运维：一批全失败时 processed 仍是 5 但 failed=5")
    void executionCarriesSucceededAndFailed() {
        JobExecutionRecorder.JobExecution allFailed = new JobExecutionRecorder.JobExecution(
                "settlementJob", Instant.EPOCH, 7, 5, 0, 5, null, "worker-1");
        SettlementJobAdmin.JobStatus status = new SettlementJobAdmin.JobStatus(
                "settlementJob", "0/2 * * * * ?", "NORMAL", null, null, List.of(allFailed));

        JobStatusView view = JobStatusView.from(status);

        assertThat(view.lastExecution().processed()).isEqualTo(5);
        assertThat(view.lastExecution().succeeded()).isZero();
        assertThat(view.lastExecution().failed()).isEqualTo(5);
        assertThat(view.executions().getFirst().failed()).isEqualTo(5);
    }

    private static JobExecutionRecorder.JobExecution execution(Instant startedAt, int processed, String error) {
        return new JobExecutionRecorder.JobExecution("settlementJob", startedAt, 12, processed, processed, 0, error, "worker-1");
    }
}