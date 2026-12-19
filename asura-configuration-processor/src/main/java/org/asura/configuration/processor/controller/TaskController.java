package org.asura.configuration.processor.controller;

import org.asura.configuration.processor.config.AsyncTaskConfig;
import org.asura.configuration.processor.config.AsyncTaskProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 把任务交给配置驱动的线程池，返回实际执行线程的名字。
 *
 * <p>线程名以 {@code async.task.thread-name-prefix} 开头，所以看一眼响应就知道配置有没有生效。</p>
 */
@RestController
@RequestMapping("/task")
public class TaskController {

    private final ThreadPoolTaskExecutor executor;

    private final AsyncTaskProperties properties;

    public TaskController(@Qualifier(AsyncTaskConfig.EXECUTOR_BEAN_NAME) ThreadPoolTaskExecutor executor,
                          AsyncTaskProperties properties) {
        this.executor = executor;
        this.properties = properties;
    }

    /**
     * @param count 提交几个任务，1~20
     * @return 每个任务实际跑在哪个线程上
     */
    @GetMapping("/run")
    public ResponseEntity<List<String>> run(@RequestParam(defaultValue = "3") int count) {
        if (count < 1 || count > 20) {
            return ResponseEntity.badRequest().body(List.of("count 取值范围 1~20"));
        }

        List<Future<String>> futures = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            futures.add(executor.submit(() -> Thread.currentThread().getName()));
        }

        List<String> names = new ArrayList<>(count);
        try {
            for (Future<String> future : futures) {
                names.add(future.get(5, TimeUnit.SECONDS));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.internalServerError().body(List.of("等待任务被中断"));
        } catch (ExecutionException | TimeoutException e) {
            return ResponseEntity.internalServerError().body(List.of("任务执行失败：" + e.getMessage()));
        }
        return ResponseEntity.ok(names);
    }

    /**
     * @return 线程池当前参数，用于和配置文件对照
     */
    @GetMapping("/pool")
    public ResponseEntity<String> pool() {
        return ResponseEntity.ok("core=%d max=%d queue=%d prefix=%s active=%d"
                .formatted(properties.corePoolSize(),
                        properties.maxPoolSize(),
                        properties.queueCapacity(),
                        properties.threadNamePrefix(),
                        executor.getActiveCount()));
    }

}