package org.asura.configuration.processor.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 把 {@link AsyncTaskProperties} 真正用起来。
 *
 * <p>原来那四个参数没有任何消费者——配置写在那儿，谁也不读，改错了也看不出来。
 * 这里建一个线程池，参数全部来自绑定结果；线程名前缀能让日志里一眼分辨出任务跑在哪个池子上。</p>
 */
@Configuration
public class AsyncTaskConfig {

    public static final String EXECUTOR_BEAN_NAME = "asuraTaskExecutor";

    @Bean(EXECUTOR_BEAN_NAME)
    public ThreadPoolTaskExecutor asuraTaskExecutor(AsyncTaskProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.corePoolSize());
        executor.setMaxPoolSize(properties.maxPoolSize());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setThreadNamePrefix(properties.threadNamePrefix());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

}