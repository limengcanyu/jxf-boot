package org.asura.skywalking.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 异步线程池。
 *
 * <p>整改前的三个问题：
 * <ul>
 *   <li>线程名是 {@code "async-task-" + thread.getId()}——{@code Thread.getId()} 在 Java 19
 *       已 deprecated，且 id 是 JVM 全局序号（可能是 23、87），日志里看不出这是第几个异步线程。
 *       改成每个池自己的自增序号，从 1 开始。</li>
 *   <li>用的是裸 {@code ThreadPoolExecutor} 作为 bean，Spring 容器关闭时不会自动
 *       {@code shutdown}，任务和线程留在那里。</li>
 *   <li>类上标了 {@code @EnableAsync}，但全模块没有一个 {@code @Async}——死配置，
 *       还会额外注册一个 {@code applicationTaskExecutor}，跟这个 bean 抢名字。</li>
 * </ul>
 */
@Configuration
public class AsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    public static final String EXECUTOR_NAME = "asyncTaskExecutor";

    @Bean(name = EXECUTOR_NAME)
    public ThreadPoolTaskExecutor asyncTaskExecutor() {
        AtomicInteger seq = new AtomicInteger();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("async-task-");
        // 每个池独立计数：async-task-1、async-task-2……
        executor.setThreadFactory(r -> {
            Thread t = new Thread(r, "async-task-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        // 队列满时在调用线程跑，不丢任务——但会拖慢请求，生产要配合监控队列长度
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        log.info("异步线程池已初始化: core={}, max={}, queue={}",
                executor.getCorePoolSize(), executor.getMaxPoolSize(), 100);
        return executor;
    }
}
