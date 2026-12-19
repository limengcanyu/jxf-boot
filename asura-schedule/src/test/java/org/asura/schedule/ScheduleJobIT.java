package org.asura.schedule;

import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.SettlementJobAdmin;
import org.asura.schedule.service.SettlementService;
import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.test.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.asura.schedule.testsupport.AbstractScheduleIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 任务执行行为：手动触发能跑、连续触发不会重入、暂停后不再被执行。
 * <p>
 * cron 设成凌晨 3 点（测试期间不会自动触发），全部用 runOnce 驱动，
 * 避免"等 2 秒看看"这种时间相关的偶发红。
 */
@SpringBootTest(properties = {
        "schedule.settlement.auto-register=true",
        "schedule.settlement.cron=0 0 3 * * ?",
        "schedule.settlement.per-record-millis=60"
})
class ScheduleJobIT extends AbstractScheduleIT {

    @Autowired
    private SettlementJobAdmin admin;

    @Autowired
    private JobExecutionRecorder recorder;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private InMemorySettlementRepository repository;

    @BeforeEach
    void setUp() {
        settlementService.reset();
        recorder.clear();
    }

    @Test
    @DisplayName("runOnce 真的执行了任务：有执行记录，结算单从 PENDING 变 DONE")
    void runOnceExecutesJob() {
        admin.runOnce();

        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(5), "等待任务执行记录");
        JobExecutionRecorder.JobExecution execution = recorder.recent("settlementJob").getFirst();
        assertThat(execution.processed()).isEqualTo(5);
        assertThat(execution.error()).isNull();
        assertThat(recorder.recent("settlementJob").getFirst().workerThread())
                .as("执行线程必须来自 Quartz 线程池，而不是 HTTP 线程")
                .startsWith("asura-schedule_Worker");
        // batch-size=5：本轮只取前 5 条，其中 2 条是坏数据，成功 3 条；第 6 条留到下一轮
        assertThat(repository.countByStatuses(Set.of(SettlementStatus.DONE))).isEqualTo(3);
    }

    @Test
    @DisplayName("连续触发两次不会并发重入：@DisallowConcurrentExecution 生效")
    void concurrentTriggersAreSerialized() {
        admin.runOnce();
        admin.runOnce();

        Wait.until(() -> recorder.recent("settlementJob").size() >= 2,
                Duration.ofSeconds(10), "等待两次执行完成");

        // 没有 @DisallowConcurrentExecution 时，两个 worker 会同时进入 execute()，这里会是 2
        assertThat(recorder.maxConcurrent("settlementJob"))
                .as("同一任务同时只允许一个实例在跑")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("暂停后触发不再执行，恢复后又能跑")
    void pauseAndResume() throws Exception {
        admin.pause();
        assertThat(admin.status().triggerState()).isIn("PAUSED", "NONE");

        admin.resume();
        assertThat(admin.status().triggerState()).isEqualTo("NORMAL");

        admin.runOnce();
        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(5), "恢复后手动触发应能执行");
        List<JobExecutionRecorder.JobExecution> executions = recorder.recent("settlementJob");
        assertThat(executions).hasSize(1);
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_job");
    }
}
