package org.asura.example;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步任务线程池。
 *
 * <p>原参数是 {@code core=50 / max=200 / queue=500}——一个示例模块上来就开 200 条线程，
 * 而且用了 {@link ThreadPoolExecutor.CallerRunsPolicy}：队列满之后由调用线程（可能是 Tomcat 工作线程）
 * 直接跑任务，等于把背压转成了请求线程阻塞。这里按"小服务"的常见量级收敛，
 * 并把拒绝策略换成 {@link ThreadPoolExecutor.AbortPolicy}——让调用方立刻拿到
 * {@link java.util.concurrent.RejectedExecutionException}，而不是悄悄拖慢请求线程。
 */
@Configuration
public class AppConfig {

    @Bean(name = "asyncTaskExecutor")
    public Executor asyncTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(200);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("async-task-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 原来手动调用 initialize()，改成 Spring 管理的 bean 后由容器负责生命周期
        return executor;
    }
}
