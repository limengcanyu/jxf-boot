package org.asura.schedule;

import org.asura.schedule.testsupport.AbstractScheduleIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.CronExpression;
import org.quartz.CronTrigger;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Date;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * cron 的时区必须来自配置，不能来自 JVM 默认时区。
 *
 * <p>这里把 zone 故意配成 {@code UTC}：开发机的 JVM 默认是 {@code Asia/Shanghai}，
 * 若代码读的是 JVM 默认值，触发器会显示 {@code Asia/Shanghai}、下次触发时刻也会差 8 小时，
 * 两条断言都会红。反过来若只断"等于 JVM 默认"，在 UTC 机器上就会假绿。
 */
@SpringBootTest(properties = {
        "schedule.settlement.cron=0 0 3 * * ?",
        "schedule.settlement.zone=UTC"
})
class CronTimeZoneIT extends AbstractScheduleIT {

    @Autowired
    private Scheduler scheduler;

    @Test
    @DisplayName("触发器带的是配置里的时区，不是 JVM 默认时区")
    void triggerUsesConfiguredZone() throws Exception {
        CronTrigger trigger = trigger();

        assertThat(trigger.getTimeZone().getID()).isEqualTo("UTC");
    }

    @Test
    @DisplayName("下次触发时刻按配置时区计算：UTC 的 03:00，不是本地 03:00")
    void nextFireTimeIsComputedInConfiguredZone() throws Exception {
        CronTrigger trigger = trigger();
        Date next = trigger.getNextFireTime();
        assertThat(next).isNotNull();

        CronExpression expected = new CronExpression("0 0 3 * * ?");
        expected.setTimeZone(TimeZone.getTimeZone("UTC"));

        // 用"下次触发前 1 分钟"做基准重算一次，避开 getNextFireTime() 取值期间刚好跨过触发点
        Date recomputed = expected.getNextValidTimeAfter(new Date(next.getTime() - 60_000));
        assertThat(next).as("触发器算出来的时刻必须与按 UTC 解释的 cron 一致").isEqualTo(recomputed);
    }

    private CronTrigger trigger() throws Exception {
        return (CronTrigger) scheduler.getTrigger(
                TriggerKey.triggerKey("settlementJobTrigger", "asura"));
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_tz");
    }
}