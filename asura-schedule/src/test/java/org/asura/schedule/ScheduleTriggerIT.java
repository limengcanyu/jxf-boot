package org.asura.schedule;

import org.asura.schedule.service.JobExecutionRecorder;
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

    @Test
    @DisplayName("cron 到点后任务自动执行，不需要任何手动调用")
    void cronTriggersJobAutomatically() {
        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(8), "等待 cron 自动触发任务");

        JobExecutionRecorder.JobExecution execution = recorder.recent("settlementJob").getFirst();
        assertThat(execution.error()).isNull();
        assertThat(execution.processed()).isPositive();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_trigger");
    }
}
