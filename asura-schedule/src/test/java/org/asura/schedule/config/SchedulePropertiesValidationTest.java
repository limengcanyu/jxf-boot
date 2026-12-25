package org.asura.schedule.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 配置校验：让"跑得很欢但一条都不处理"的配置在启动时就炸，而不是靠运维盯日志发现。
 */
class SchedulePropertiesValidationTest {

    @Test
    @DisplayName("batch-size=0 直接拒绝启动：limit=0 永远捞不到单，是静默停摆")
    void rejectsZeroBatchSize() {
        assertThatThrownBy(() -> settlement("settlementJob", "0/2 * * * * ?", 0, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch-size");
        assertThatThrownBy(() -> settlement("settlementJob", "0/2 * * * * ?", -1, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch-size");
    }

    @Test
    @DisplayName("batch-size=1 是合法下界：一轮只处理一条")
    void acceptsBatchSizeOne() {
        assertThat(settlement("settlementJob", "0/2 * * * * ?", 1, 3, Duration.ZERO).batchSize())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("max-retry=0 是合法配置（只跑一次不重试），负数才拒绝")
    void acceptsZeroMaxRetryButRejectsNegative() {
        assertThatCode(() -> settlement("settlementJob", "0/2 * * * * ?", 5, 0, Duration.ZERO))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> settlement("settlementJob", "0/2 * * * * ?", 5, -1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-retry");
    }

    @Test
    @DisplayName("cron、job-name 为空与 per-record-millis 为负都拒绝")
    void rejectsBlankNamesAndNegativeDuration() {
        assertThatThrownBy(() -> settlement(" ", "0/2 * * * * ?", 5, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("job-name");
        assertThatThrownBy(() -> settlement("settlementJob", "", 5, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cron");
        assertThatThrownBy(() -> settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("per-record-millis");
        assertThatThrownBy(() -> settlement("settlementJob", "0/2 * * * * ?", 5, 3, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("per-record-millis");
    }

    @Test
    @DisplayName("job-name 与 cron 传 null 也要被拦下（YAML 里漏了键就是 null，不是空串）")
    void rejectsNullNames() {
        assertThatThrownBy(() -> settlement(null, "0/2 * * * * ?", 5, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("job-name");
        assertThatThrownBy(() -> settlement("settlementJob", null, 5, 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cron");
    }

    @Test
    @DisplayName("zone 缺省是 Asia/Shanghai；显式给非法时区在启动时就被拒绝")
    void zoneDefaultsAndRejectsInvalid() {
        assertThat(new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, true, null).zone())
                .as("没配 zone（YAML 漏键就是 null）时走业务默认时区，不是 JVM 默认时区")
                .isEqualTo(ScheduleProperties.DEFAULT_ZONE);
        assertThat(new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, true, " ").zone())
                .as("YAML 里漏了键或写了空白，都按默认时区处理，而不是让 Quartz 拿到 GMT")
                .isEqualTo(ScheduleProperties.DEFAULT_ZONE);

        assertThatThrownBy(() -> new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, true, "Asia/Shang_hai"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zone");
    }

    @Test
    @DisplayName("缺 settlement 时给默认值，默认值本身必须过校验")
    void defaultsAreValid() {
        ScheduleProperties properties = new ScheduleProperties(null);

        assertThat(properties.settlement()).isNotNull();
        assertThat(properties.settlement().batchSize()).isEqualTo(5);
        assertThat(properties.settlement().maxRetry()).isEqualTo(3);
        assertThat(properties.settlement().autoRegister()).isTrue();
        assertThat(properties.settlement().zone()).isEqualTo(ScheduleProperties.DEFAULT_ZONE);
    }

    private static ScheduleProperties.Settlement settlement(String jobName, String cron, int batchSize,
                                                           int maxRetry, Duration perRecordMillis) {
        return new ScheduleProperties.Settlement(jobName, cron, batchSize, maxRetry, perRecordMillis, true,
                ScheduleProperties.DEFAULT_ZONE);
    }
}
