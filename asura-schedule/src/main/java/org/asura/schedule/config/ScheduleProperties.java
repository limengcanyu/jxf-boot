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
    }
}