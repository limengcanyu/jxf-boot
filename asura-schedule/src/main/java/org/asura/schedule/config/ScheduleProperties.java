package org.asura.schedule.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 定时任务配置。
 * <p>
 * cron 与批量参数全部外置：改调度节律不该重新编译，更不该让测试等真实时间。
 */
@ConfigurationProperties(prefix = "schedule")
public record ScheduleProperties(Settlement settlement) {

    public ScheduleProperties {
        if (settlement == null) {
            settlement = new Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ofMillis(60), true);
        }
    }

    /**
     * @param autoRegister 启动时是否直接挂上 cron 触发器；测试里关掉，改用手动触发
     */
    public record Settlement(String jobName,
                             String cron,
                             int batchSize,
                             int maxRetry,
                             Duration perRecordMillis,
                             boolean autoRegister) {

        /**
         * 启动即校验配置，不要等第一次触发才发现"参数没意义"。
         *
         * <p>{@code batchSize=0} 与负数一样是静默停摆：{@code findRetryable(limit=0)} 永远返回空，
         * 任务跑得很欢、一条都不处理，从日志和接口上都看不出配置错了。这类错误应该在启动时炸，
         * 而不是让运维盯着一个"正常"的任务怀疑下游。
         */
        public Settlement {
            if (jobName == null || jobName.isBlank()) {
                throw new IllegalArgumentException("schedule.settlement.job-name 不能为空");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("schedule.settlement.batch-size 必须大于 0：" + batchSize);
            }
            if (maxRetry < 0) {
                throw new IllegalArgumentException("schedule.settlement.max-retry 不能为负（0 表示只跑一次不重试）：" + maxRetry);
            }
            if (cron == null || cron.isBlank()) {
                throw new IllegalArgumentException("schedule.settlement.cron 不能为空");
            }
            if (perRecordMillis == null || perRecordMillis.isNegative()) {
                throw new IllegalArgumentException("schedule.settlement.per-record-millis 不能为负：" + perRecordMillis);
            }
        }
    }
}