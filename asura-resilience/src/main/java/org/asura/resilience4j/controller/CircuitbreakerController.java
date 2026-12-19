package org.asura.resilience4j.controller;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RequestMapping("/circuitbreaker")
@RestController
public class CircuitbreakerController {

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    /**
     * http://localhost:8080/circuitbreaker/circuitBreakerNoFallbackMethod
     *
     * @return
     * @throws Exception
     */
    @GetMapping("/circuitBreakerNoFallbackMethod")
    @CircuitBreaker(name = "backendA")
    public String circuitBreakerNoFallbackMethod() throws Exception {
        throw new Exception("服务异常1");
    }

    /**
     * http://localhost:8080/circuitbreaker/circuitBreakerWithFallbackMethod?fail=true
     *
     * <p>{@code fail} 原先来自 {@code new Random().nextInt(2)}：同一个 URL 一会儿正常、一会儿 500，
     * 既不能复现，也没法写断言（测试只能退化成"失败次数落在 0..40 之间"这种什么都没钉住的写法）。
     * 改成显式参数：默认成功，{@code ?fail=true} 稳定失败。
     *
     * @return
     * @throws Exception
     */
    @GetMapping("/circuitBreakerWithFallbackMethod")
    @CircuitBreaker(name = "backendB", fallbackMethod = "circuitBreakerFallBack")
    public String circuitBreakerWithFallbackMethod(@RequestParam(defaultValue = "false") boolean fail) throws Exception {
        if (fail) {
            throw new Exception("服务异常2");
        }
        return "正常结果";
    }

    /**
     * fallback 的参数列表必须与原方法一致，最多再追加一个 Throwable——这里接 {@link Exception}，
     * 既能接住熔断打开时的 {@link CallNotPermittedException}，也能接住方法体自己抛的业务异常。
     * 原来只声明 {@code CallNotPermittedException}，方法体抛的普通异常压根进不了兜底、直接 500，
     * 看上去就像"配了 fallback 却没生效"。
     */
    private String circuitBreakerFallBack(boolean fail, Exception e) {
        log.debug("熔断器启动，拒绝访问资源 ...... fail={}", fail);

        // 名字必须与 @CircuitBreaker(name = "backendB") 对齐。Registry 的 circuitBreaker(name)
        // 本质是 computeIfAbsent：名字写错不会报错，而是用默认配置现场造一个"幽灵实例"——
        // 日志里永远是 CLOSED、指标全 0，而且它会一直留在注册表里，排障时把人带偏。
        io.github.resilience4j.circuitbreaker.CircuitBreaker backendB = circuitBreakerRegistry.circuitBreaker("backendB");
        io.github.resilience4j.circuitbreaker.CircuitBreaker.Metrics metrics = backendB.getMetrics();

        log.debug("方法降级中：state: {} , metrics[ failureRate: {} , bufferedCalls: {} , failedCalls: {} , successCalls: {} , notPermittedCalls: {} ]",
                backendB.getState(), metrics.getFailureRate(), metrics.getNumberOfBufferedCalls(), metrics.getNumberOfFailedCalls(),
                metrics.getNumberOfSuccessfulCalls(), metrics.getNumberOfNotPermittedCalls());

        return "熔断结果";
    }

}