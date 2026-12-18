package org.asura.resilience4j.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 给 {@code @TimeLimiter} 用的专用线程池。
 *
 * <p>原来 controller 里直接 {@code CompletableFuture.supplyAsync(...)}，用的是
 * {@link java.util.concurrent.ForkJoinPool#commonPool()}——它的并行度只有 "核数 - 1"，
 * 而这条任务要阻塞睡 3 秒（超时后也不一定停）。几个并发请求就能把 commonPool 占满，
 * 连带把同 JVM 里所有 parallel stream、其它 {@code supplyAsync} 一起排队。
 * 公共池是全局共享资源，不该拿来跑会阻塞的业务调用。
 *
 * <p>这里给一个有界池：队列满了直接拒绝（{@link ThreadPoolExecutor.AbortPolicy}），
 * 由 {@code ResilienceExceptionHandler} 把 {@code RejectedExecutionException} 翻成 429，
 * 而不是无声地把任务堆在无界队列里把内存吃光。
 */
@Configuration
public class TimeLimiterExecutorConfig {

    @Bean(name = "timeLimiterExecutor", destroyMethod = "shutdown")
    public ExecutorService timeLimiterExecutor() {
        AtomicInteger seq = new AtomicInteger();
        return new ThreadPoolExecutor(
                2, 8, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(64),
                r -> {
                    Thread thread = new Thread(r, "timelimiter-" + seq.incrementAndGet());
                    // 演示应用：不阻止 JVM 退出
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }
}