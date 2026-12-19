package org.asura.schedule;

import org.asura.schedule.job.SettlementJob;
import org.asura.schedule.testsupport.AbstractScheduleIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 调度配置的"静态契约"：任务真的进库了、并发确实被禁了。
 * <p>
 * 这里关掉 cron，只验证注册与存储——让它和时间无关，永不偶发红。
 */
@SpringBootTest(properties = "schedule.settlement.auto-register=false")
class QuartzJobStoreIT extends AbstractScheduleIT {

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("JobStore 是 jdbc：QRTZ_JOB_DETAILS 里有任务行，不是 RAMJobStore")
    void jobIsPersistedInQuartzTables() {
        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from QRTZ_JOB_DETAILS where JOB_NAME = ? and JOB_GROUP = ?",
                Integer.class, "settlementJob", "asura");

        // RAMJobStore 下这张表根本不会存在，更不会有行
        assertThat(rows).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from QRTZ_LOCKS", Integer.class))
                .as("QRTZ_LOCKS 是 jdbc store 的标志表")
                .isPositive();
    }

    @Test
    @DisplayName("auto-register=false 只建任务定义、不挂触发器：任务在库里，但不会被时间驱动")
    void jobExistsWithoutTriggerWhenAutoRegisterDisabled() throws Exception {
        assertThat(scheduler.checkExists(JobKey.jobKey("settlementJob", "asura"))).isTrue();
        assertThat(scheduler.checkExists(TriggerKey.triggerKey("settlementJobTrigger", "asura"))).isFalse();
    }

    @Test
    @DisplayName("任务类标注了 @DisallowConcurrentExecution——去掉它，批处理就会重入")
    void jobDisallowsConcurrentExecution() {
        assertThat(SettlementJob.class.isAnnotationPresent(DisallowConcurrentExecution.class)).isTrue();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_store");
    }
}
