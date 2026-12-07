package org.asura.completablefuture.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 两种执行器，按任务形态选：
 * - 虚拟线程：IO 等待多（HTTP、DB、MQ），线程便宜，按任务创建；
 * - 平台线程池：CPU 密集或需要限并发的场景，队列必须有界。
 *
 * 都不要用 CompletableFuture 的默认线程池（ForkJoinPool.commonPool）：
 * 它是全 JVM 共享的，一处慢任务会拖累所有模块，而且线程数不可控。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class AsyncExecutorConfig {

    /** 虚拟线程执行器，IO 密集任务的默认选择 */
    @Bean(name = "virtualThreadExecutor", destroyMethod = "close")
    public ExecutorService virtualThreadExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * 平台线程池，用于限并发或 CPU 密集任务。
     *
     * 队列容量必须有限：无界队列下 maximumPoolSize 永远用不上，任务会一直堆积到 OOM。
     * 拒绝策略用 CallerRunsPolicy，把压力反压给调用方，而不是静默丢任务。
     */
    @Bean(name = "ioExecutor", destroyMethod = "shutdown")
    public ExecutorService ioExecutor() {
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "asura-io-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                8,
                32,
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(200),
                factory,
                new ThreadPoolExecutor.CallerRunsPolicy());
    }
}
