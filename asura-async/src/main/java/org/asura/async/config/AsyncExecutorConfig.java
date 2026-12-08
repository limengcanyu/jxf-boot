package org.asura.async.config;

import org.asura.async.support.TenantTaskDecorator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步执行器配置。
 * <p>
 * 这里的每一个参数都是为了"出事时能看出来、不会悄悄积压"：
 * <ul>
 *   <li>队列有界（容量过大会把 OOM 藏到最后一刻）；</li>
 *   <li>拒绝策略用 {@code AbortPolicy}——池满时立刻抛异常，让调用方拿到 503，而不是把任务堆进队列慢慢等；</li>
 *   <li>关闭时等待在跑的任务结束（{@code waitForTasksToCompleteOnShutdown}），避免重启丢任务；</li>
 *   <li>带 {@link TenantTaskDecorator}，上下文能进工作线程。</li>
 * </ul>
 */
@Configuration
@EnableAsync
@EnableConfigurationProperties(AsyncProperties.class)
public class AsyncExecutorConfig {

    /** 显式指定执行器名，别依赖"容器里恰好只有一个 TaskExecutor"这种隐式约定 */
    public static final String EXECUTOR_BEAN = "asyncTaskExecutor";

    private static final Logger log = LoggerFactory.getLogger(AsyncExecutorConfig.class);

    @Bean(name = EXECUTOR_BEAN)
    public ThreadPoolTaskExecutor asyncTaskExecutor(AsyncProperties properties) {
        AsyncProperties.Pool pool = properties.pool();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(pool.coreSize());
        executor.setMaxPoolSize(pool.maxSize());
        executor.setQueueCapacity(pool.queueCapacity());
        executor.setThreadNamePrefix(pool.threadNamePrefix());
        executor.setKeepAliveSeconds((int) pool.keepAlive().toSeconds());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setTaskDecorator(new TenantTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        log.info("异步线程池已配置 core={} max={} queue={} prefix={}",
                pool.coreSize(), pool.maxSize(), pool.queueCapacity(), pool.threadNamePrefix());
        return executor;
    }
}