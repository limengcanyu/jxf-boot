package org.asura.redisson.executor;

import org.redisson.api.RExecutorService;
import org.redisson.api.RedissonClient;
import org.redisson.api.WorkerOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 把本实例注册成 Redis 分布式任务的 worker。
 *
 * <p>三个容易踩的点：</p>
 * <ul>
 *   <li>worker 线程池必须用<b>守护线程或可关闭的池</b>，否则 JVM 不会退出（测试里尤其明显）；</li>
 *   <li>{@code taskTimeout} 要给足，超时后 Redisson 会重试/判失败，长任务会被打断；</li>
 *   <li>应用关闭时要 {@code deregisterWorkers()}，否则 Redis 里会残留本实例的 worker 记录。</li>
 * </ul>
 */
@Component
public class TaskWorkerRegistrar {

    public static final String EXECUTOR_NAME = "asura:executor";
    private static final Logger log = LoggerFactory.getLogger(TaskWorkerRegistrar.class);

    private final RedissonClient redissonClient;
    private final int workerCount;
    private ExecutorService workerPool;

    public TaskWorkerRegistrar(RedissonClient redissonClient,
                               @org.springframework.beans.factory.annotation.Value("${asura.task.workers:2}") int workerCount) {
        if (workerCount < 1) {
            // 交给 Executors.newFixedThreadPool 只会得到 "nThreads <= 0"，看不出是哪个配置项写错了
            throw new IllegalArgumentException("asura.task.workers 必须大于 0，当前 " + workerCount);
        }
        this.redissonClient = redissonClient;
        this.workerCount = workerCount;
    }

    @PostConstruct
    void register() {
        workerPool = Executors.newFixedThreadPool(workerCount, daemonThreadFactory());
        RExecutorService executor = redissonClient.getExecutorService(EXECUTOR_NAME);
        executor.registerWorkers(WorkerOptions.defaults()
                .workers(workerCount)
                .executorService(workerPool)
                .taskTimeout(30, TimeUnit.SECONDS));
        log.info("已注册分布式任务 worker: executor={} workers={}", EXECUTOR_NAME, workerCount);
    }

    @PreDestroy
    void shutdown() {
        try {
            redissonClient.getExecutorService(EXECUTOR_NAME).deregisterWorkers();
        } catch (RuntimeException e) {
            log.warn("注销 worker 失败（可能 Redis 已不可用）: {}", e.getMessage());
        }
        if (workerPool != null) {
            workerPool.shutdownNow();
        }
    }

    private ThreadFactory daemonThreadFactory() {
        AtomicInteger seq = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "asura-task-worker-" + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}