package org.asura.schedule.config;

import org.asura.schedule.service.SettlementJobAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 任务注册。
 * <p>
 * 放在 {@link ApplicationRunner} 里而不是 {@code @PostConstruct}：Scheduler 由 Boot 创建并启动，
 * 过早注册会拿到还没启动的实例，甚至触发"调度器已关闭"的异常。
 */
@Configuration
@EnableConfigurationProperties(ScheduleProperties.class)
public class QuartzJobConfig {

    private static final Logger log = LoggerFactory.getLogger(QuartzJobConfig.class);

    @Bean
    public ApplicationRunner settlementJobRegistrar(SettlementJobAdmin admin, ScheduleProperties properties) {
        return args -> {
            admin.ensureRegistered();
            if (properties.settlement().autoRegister()) {
                log.info("结算任务已按 cron={} 自动调度", properties.settlement().cron());
            } else {
                log.info("auto-register=false：只注册任务定义，不挂 cron（手动触发模式）");
            }
        };
    }
}