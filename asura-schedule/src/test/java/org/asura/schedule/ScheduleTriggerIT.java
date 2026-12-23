package org.asura.schedule;

import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.schedule.service.SettlementJobAdmin;
import org.asura.test.Wait;
import org.asura.schedule.testsupport.AbstractScheduleIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 唯一一条"真让时间驱动"的测试：cron 每 1 秒触发一次，不做任何手动干预，等它自己跑起来。
 * <p>
 * 这条用来防止"注册了任务但触发器根本没生效"——那类 bug 在其它用手动触发的测试里完全看不出来。
 */
@SpringBootTest(properties = {
        "schedule.settlement.cron=0/1 * * * * ?",
        "schedule.settlement.per-record-millis=10"
})
class ScheduleTriggerIT extends AbstractScheduleIT {

    @Autowired
    private JobExecutionRecorder recorder;

    @Autowired
    private SettlementJobAdmin admin;

    @Test
    @DisplayName("cron 到点后任务自动执行，不需要任何手动调用")
    void cronTriggersJobAutomatically() {
        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(8), "等待 cron 自动触发任务");

        JobExecutionRecorder.JobExecution execution = recorder.recent("settlementJob").getFirst();
        assertThat(execution.error()).isNull();
        assertThat(execution.processed()).isPositive();
    }

    /**
     * 暂停后接口不该再报"下次触发时间"。
     * <p>
     * 真机上这一条最容易骗人：{@code pauseTrigger} 之后 Quartz 仍保留 {@code nextFireTime}，
     * 于是响应长这样 {@code triggerState=PAUSED, nextFireTime=11:12:20}，而查询时已经是 11:12:29。
     * 单测只能钉住"我给的是 null"，这条 IT 钉的是"真 Quartz 在暂停态下确实会留下陈旧时间"——
     * 哪天框架改了行为，这条会先红。
     */
    @Test
    @DisplayName("暂停后不再报下次触发时间，恢复后重新给出")
    void pausedJobReportsNoNextFireTime() {
        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(8), "先让 cron 自己跑起来，才有 previousFireTime 可比");

        admin.pause();
        try {
            SettlementJobAdmin.JobStatus paused = admin.status();
            assertThat(paused.triggerState()).isEqualTo("PAUSED");
            assertThat(paused.nextFireTime()).isNull();
            assertThat(paused.previousFireTime()).isNotNull();
        } finally {
            admin.resume();
        }

        // 恢复的瞬间可能正好卡在"上一轮还在跑"的 BLOCKED 上（cron 每秒一次、单轮 60ms），
        // 直接断 NORMAL 会偶发红；这里等它回到可调度状态，再断真正要验的"下次触发时间回来了"
        Wait.until(() -> "NORMAL".equals(admin.status().triggerState()),
                Duration.ofSeconds(8), "等待触发器恢复为 NORMAL");
        SettlementJobAdmin.JobStatus resumed = admin.status();
        assertThat(resumed.nextFireTime()).as("恢复后必须重新给出下次触发时间").isNotNull();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_trigger");
    }
}
