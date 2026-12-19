package org.asura.resilience4j.controller;

import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
@RequestMapping("/timelimiter")
@RestController
public class TimelimiterController {

    @Autowired
    private TimeLimiterRegistry timeLimiterRegistry;

    /**
     * 专用线程池，见 {@code TimeLimiterExecutorConfig}。
     * 公共 ForkJoinPool 的并行度只有 "核数 - 1"，拿它跑会阻塞 3 秒的任务，会把整台 JVM 的
     * parallel stream 和其它 {@code supplyAsync} 一起拖住。
     */
    @Autowired
    @Qualifier("timeLimiterExecutor")
    private ExecutorService executor;

    /**
     * http://localhost:8080/timelimiter/backendB
     *
     * @return
     * @throws Exception
     */
    @GetMapping("/backendB")
    @TimeLimiter(name = "backendB", fallbackMethod = "timelimiterFallBack")
    public CompletableFuture<String> backendB() throws Exception {
        return CompletableFuture.supplyAsync(() -> {
            try {
                TimeUnit.SECONDS.sleep(3);
            } catch (InterruptedException e) {
                // 线程池被 shutdownNow（应用下线、池被关）时走到这里：先恢复中断标记再抛出，
                // 否则上层只看到一层 RuntimeException，看不出"这次是被打断的"
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
            return "异步超时器 正常结果";
        }, executor);
    }

    private CompletableFuture<String> timelimiterFallBack(Exception e) {
        log.debug("异步超时器启动，返回回调结果 ......", e);
        // fallback 只是给一句兜底文案，没必要再排一次队——原来又 supplyAsync 了一次，白占一个池线程
        return CompletableFuture.completedFuture("异步超时器 回调结果");
    }

}