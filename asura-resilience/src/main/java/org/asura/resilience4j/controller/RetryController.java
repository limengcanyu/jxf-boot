package org.asura.resilience4j.controller;

import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.HttpRetryException;
import java.util.concurrent.TimeoutException;

@Slf4j
@RequestMapping("/retry")
@RestController
public class RetryController {

    @Autowired
    private RetryRegistry retryRegistry;

    /**
     * http://localhost:8080/retry/backendA
     *
     * @return
     * @throws Exception
     */
    @GetMapping("/backendA")
    @Retry(name = "backendA", fallbackMethod = "fallBackByRetry")
    public String backendA() throws Exception {
        log.debug("RetryController backendA ......");
        throw new TimeoutException();
    }

    // 降级处理 捕获异常与抛出的异常对应
    private String fallBackByRetry(TimeoutException e) {
        log.debug("重试控制器开启，重试访问资源 ......");

        // 名字要与 @Retry(name = "backendA") 对齐：Registry 是 computeIfAbsent，写错名字会静默造一个
        // 默认配置的"幽灵 Retry"，指标永远 0，日志看着像"重试根本没发生"
        io.github.resilience4j.retry.Retry backendA = retryRegistry.retry("backendA");
        io.github.resilience4j.retry.Retry.Metrics metrics = backendA.getMetrics();

        log.debug("方法重试中：metrics[ " +
                        "numberOfFailedCallsWithoutRetryAttempt: {} , " +
                        "numberOfFailedCallsWithRetryAttempt: {} , " +
                        "numberOfSuccessfulCallsWithoutRetryAttempt: {} , " +
                        "numberOfSuccessfulCallsWithRetryAttempt: {} " +
                        "]",
                metrics.getNumberOfFailedCallsWithoutRetryAttempt(),
                metrics.getNumberOfFailedCallsWithRetryAttempt(),
                metrics.getNumberOfSuccessfulCallsWithoutRetryAttempt(),
                metrics.getNumberOfSuccessfulCallsWithRetryAttempt());

        return "retry fallBack result";
    }

}
