package org.asura.schedule.config;

import org.asura.schedule.service.SettlementJobAdmin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 启动注册器：无论 autoRegister 真假，任务定义都必须先写进 JobStore。
 */
class QuartzJobConfigTest {

    private final QuartzJobConfig config = new QuartzJobConfig();

    @Test
    @DisplayName("autoRegister=true：runner 触发 ensureRegistered")
    void runnerRegistersWithCron() throws Exception {
        SettlementJobAdmin admin = mock(SettlementJobAdmin.class);
        ApplicationRunner runner = config.settlementJobRegistrar(admin, properties(true));

        runner.run(null);

        verify(admin).ensureRegistered();
    }

    @Test
    @DisplayName("autoRegister=false：仍注册任务定义（手动触发依赖它）")
    void runnerRegistersWithoutCron() throws Exception {
        SettlementJobAdmin admin = mock(SettlementJobAdmin.class);
        ApplicationRunner runner = config.settlementJobRegistrar(admin, properties(false));

        runner.run(null);

        verify(admin).ensureRegistered();
    }

    @Test
    @DisplayName("ScheduleProperties 缺 settlement 时给默认值，不 NPE")
    void propertiesFallback() {
        ScheduleProperties properties = new ScheduleProperties(null);

        assertThat(properties.settlement().jobName()).isEqualTo("settlementJob");
        assertThat(properties.settlement().batchSize()).isEqualTo(5);
        assertThat(properties.settlement().maxRetry()).isEqualTo(3);
        assertThat(properties.settlement().perRecordMillis()).isEqualTo(Duration.ofMillis(60));
        assertThat(properties.settlement().autoRegister()).isTrue();
    }

    @Test
    @DisplayName("ScheduleProperties 正常绑定")
    void propertiesBound() {
        ScheduleProperties properties = properties(true);

        assertThatDefaults(properties);
    }

    private static void assertThatDefaults(ScheduleProperties properties) {
        assertThat(properties.settlement().jobName()).isEqualTo("settlementJob");
        assertThat(properties.settlement().batchSize()).isEqualTo(5);
        assertThat(properties.settlement().maxRetry()).isEqualTo(3);
        assertThat(properties.settlement().perRecordMillis()).isEqualTo(Duration.ZERO);
    }

    private static ScheduleProperties properties(boolean autoRegister) {
        return new ScheduleProperties(new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, autoRegister,
                ScheduleProperties.DEFAULT_ZONE));
    }
}